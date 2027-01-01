/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

/* eumail: the translator's worker on the phone. Taken from Mozilla's
 * translations-engine.worker.js (toolkit/components/translations, as shipped in Thunderbird 161.0) and cut down
 * to what a hidden Android WebView needs: the same text cleaning, the same model set-up (alignments, the Marian
 * settings, the vocabulary rules), the same call into Bergamot (one model, or two through English). Left out:
 * Firefox's work queues per window, its profiler marks, its mocked engine. Changed: the messages (below), and
 * nothing here uses a timer, a privileged API or a network request.
 *
 * It runs after gemm.js and bergamot-translator.js in one script (engine.js joins them), which gives `loadBergamot`.
 * That file and the translator binary (.wasm) must be of the same major version: see docs/EUMAIL.md §14 (the phone).
 *
 *   in   { type: "initialize", wasm: ArrayBuffer, models: [{ sourceLanguage, targetLanguage,
 *            files: { model|vocab|srcvocab|trgvocab|lex: { buffer: ArrayBuffer, name } } }] }
 *   out  { type: "initialized" } | { type: "failed", error }
 *   in   { type: "translate", id, text, html }
 *   out  { type: "translated", id, text } | { type: "untranslated", id, error }
 */

"use strict";

/* global loadBergamot */

/**
 * The alignment for each file type, file type strings should be same as in the
 * model registry.
 */
const MODEL_FILE_ALIGNMENTS = {
  model: 256,
  lex: 64,
  vocab: 64,
  srcvocab: 64,
  trgvocab: 64,
};

/**
 * This regex matches the whitespace before and after a text, so that it is preserved.
 */
const WHITESPACE_REGEX = /^(\s*)(.*?)(\s*)$/s;

/**
 * See Mozilla's file for the why: a space between full-width punctuation and a Left Double Quotation Mark
 * makes the sentence break fall where it belongs.
 */
const FULL_WIDTH_PUNCTUATION_REGEX = /([。！？])“/g;
const FULL_WIDTH_PUNCTUATION_LANGUAGE_TAGS = ["ja", "ko", "zh"];

/**
 * Do any cleaning steps for the text that are required before sending it into
 * the translation engine.
 *
 * @param {string} sourceLanguage - The BCP-47 language tag for the source language.
 * @param {string} sourceText - The source text to be cleaned.
 * @returns {{ whitespaceBefore: string, whitespaceAfter: string, cleanedSourceText: string }}
 */
function cleanText(sourceLanguage, sourceText) {
  // Whitespace at the beginning or end can confuse translations, but can affect the
  // presentation of the final result.
  const result = WHITESPACE_REGEX.exec(sourceText);
  if (!result) {
    throw new Error("The whitespace regex should always return a result.");
  }
  const whitespaceBefore = result[1];
  const whitespaceAfter = result[3];
  let cleanedSourceText = result[2];

  // Remove any soft hyphens, as they will break tokenization.
  cleanedSourceText = cleanedSourceText.replaceAll("­", "");

  if (FULL_WIDTH_PUNCTUATION_LANGUAGE_TAGS.includes(sourceLanguage.split("-")[0])) {
    cleanedSourceText = cleanedSourceText.replaceAll(
      FULL_WIDTH_PUNCTUATION_REGEX,
      "$1 “"
    );
  }

  return { whitespaceBefore, whitespaceAfter, cleanedSourceText };
}

/** @type {Engine | null} */
let engine = null;

addEventListener("message", async ({ data }) => {
  if (data.type === "initialize") {
    try {
      if (engine) {
        throw new Error("The Translations engine must not be re-initialized.");
      }
      const began = performance.now();
      const bergamot = await BergamotUtils.initializeWasm(data.wasm);
      const program = performance.now();
      engine = new Engine(
        data.models[0].sourceLanguage,
        data.models[data.models.length - 1].targetLanguage,
        bergamot,
        data.models
      );
      postMessage({
        type: "initialized",
        program: Math.round(program - began),
        languages: Math.round(performance.now() - program),
        sums: typeof WebAssembly.mozIntGemm == "function" ? "quick sums" : "SLOW sums",
      });
    } catch (error) {
      postMessage({ type: "failed", error: String(error?.message || error) });
    }
    return;
  }
  if (data.type === "translateMany") {
    // eumail (2026-12-21, "insanely slow"): a whole mail's pieces in ONE call, so Bergamot batches them itself
    try {
      if (!engine) {
        throw new Error("The translator was asked before it was ready.");
      }
      const cleaned = data.texts.map(t => cleanText(engine.sourceLanguage, t));
      const out = engine.translateMany(cleaned.map(c => c.cleanedSourceText), !!data.html);
      postMessage({
        type: "translated",
        id: data.id,
        texts: cleaned.map((c, i) => c.whitespaceBefore + (out[i] || "") + c.whitespaceAfter),
      });
    } catch (error) {
      postMessage({ type: "untranslated", id: data.id, error: String(error?.message || error) });
    }
    return;
  }
  if (data.type === "translate") {
    try {
      if (!engine) {
        throw new Error("The translator was asked before it was ready.");
      }
      const { whitespaceBefore, whitespaceAfter, cleanedSourceText } =
        cleanText(engine.sourceLanguage, data.text);
      const targetText = cleanedSourceText
        ? engine.translate(cleanedSourceText, !!data.html)
        : "";
      postMessage({
        type: "translated",
        id: data.id,
        text: whitespaceBefore + targetText + whitespaceAfter,
      });
    } catch (error) {
      postMessage({
        type: "untranslated",
        id: data.id,
        error: String(error?.message || error),
      });
    }
  }
});

/**
 * The Engine is created once for a language pair. The initialization process copies the
 * ArrayBuffers for the language buffers from JS-managed ArrayBuffers, to aligned
 * internal memory for the wasm heap.
 */
class Engine {
  /**
   * @param {string} sourceLanguage
   * @param {string} targetLanguage
   * @param {Bergamot} bergamot
   * @param {Array<{sourceLanguage: string, targetLanguage: string, files: object}>} models
   */
  constructor(sourceLanguage, targetLanguage, bergamot, models) {
    this.sourceLanguage = sourceLanguage;
    this.targetLanguage = targetLanguage;
    this.bergamot = bergamot;
    this.languageTranslationModels = models.map(model =>
      BergamotUtils.constructSingleTranslationModel(bergamot, model)
    );
    this.translationService = new bergamot.BlockingService({
      // Caching is disabled (see https://github.com/mozilla/firefox-translations/issues/288)
      cacheSize: 0,
    });
  }

  /**
   * eumail: many texts in one call (empty ones answered empty, never sent: they break the translation).
   *
   * @param {string[]} texts
   * @param {boolean} isHTML
   * @returns {string[]}
   */
  translateMany(texts, isHTML) {
    const messages = new this.bergamot.VectorString();
    const options = new this.bergamot.VectorResponseOptions();
    const where = [];
    texts.forEach((t, i) => {
      if (t) {
        messages.push_back(t);
        options.push_back({ qualityScores: false, alignment: true, html: isHTML });
        where.push(i);
      }
    });
    let responses;
    try {
      const out = texts.map(() => "");
      if (messages.size() === 0) {
        return out;
      }
      if (this.languageTranslationModels.length === 1) {
        responses = this.translationService.translate(this.languageTranslationModels[0], messages, options);
      } else if (this.languageTranslationModels.length === 2) {
        responses = this.translationService.translateViaPivoting(
          this.languageTranslationModels[0], this.languageTranslationModels[1], messages, options);
      } else {
        throw new Error("Too many models were provided to the translation worker.");
      }
      where.forEach((i, k) => { out[i] = responses.get(k).getTranslatedText(); });
      return out;
    } finally {
      messages?.delete();
      options?.delete();
      responses?.delete();
    }
  }

  /**
   * Run the translation models to perform a translation. This
   * blocks the worker thread until it is completed.
   *
   * @param {string} sourceText
   * @param {boolean} isHTML
   * @returns {string}
   */
  translate(sourceText, isHTML) {
    const { messages, options } = BergamotUtils.getTranslationArgs(
      this.bergamot,
      sourceText,
      isHTML
    );
    let responses;
    try {
      if (messages.size() === 0) {
        return "";
      }

      if (this.languageTranslationModels.length === 1) {
        responses = this.translationService.translate(
          this.languageTranslationModels[0],
          messages,
          options
        );
      } else if (this.languageTranslationModels.length === 2) {
        responses = this.translationService.translateViaPivoting(
          this.languageTranslationModels[0],
          this.languageTranslationModels[1],
          messages,
          options
        );
      } else {
        throw new Error(
          "Too many models were provided to the translation worker."
        );
      }

      return responses.get(0).getTranslatedText();
    } finally {
      // Free up any memory that was allocated. This will always run.
      messages?.delete();
      options?.delete();
      responses?.delete();
    }
  }
}

/**
 * Static utilities to help work with the Bergamot wasm module.
 */
class BergamotUtils {
  /**
   * Construct a single translation model.
   *
   * @param {Bergamot} bergamot
   * @param {{sourceLanguage: string, targetLanguage: string, files: object}} translationModelPayload
   * @returns {Bergamot["TranslationModel"]}
   */
  static constructSingleTranslationModel(bergamot, translationModelPayload) {
    const { sourceLanguage, targetLanguage, files } = translationModelPayload;

    const { model, lex, vocab, srcvocab, trgvocab } =
      BergamotUtils.allocateModelMemory(bergamot, files);

    // Set up the vocab list, which could either be a single "vocab" model, or a
    // "srcvocab" and "trgvocab" pair.
    const vocabList = new bergamot.AlignedMemoryList();

    if (vocab) {
      vocabList.push_back(vocab);
    } else if (srcvocab && trgvocab) {
      vocabList.push_back(srcvocab);
      vocabList.push_back(trgvocab);
    } else {
      throw new Error("Vocabulary key is not found.");
    }

    const config = BergamotUtils.generateTextConfig({
      "beam-size": "1",
      normalize: "1.0",
      "word-penalty": "0",
      "max-length-break": "128",
      "mini-batch-words": "1024",
      workspace: "128",
      "max-length-factor": "2.0",
      "skip-cost": "true", // disable quality model
      "cpu-threads": "0",
      quiet: "true",
      "quiet-translation": "true",
      "gemm-precision": String(files.model.name || "").endsWith("intgemm8.bin")
        ? "int8shiftAll"
        : "int8shiftAlphaAll",
      alignment: "soft",
    });

    return new bergamot.TranslationModel(
      sourceLanguage,
      targetLanguage,
      config,
      model,
      lex ?? null,
      vocabList,
      null // no quality model
    );
  }

  /**
   * The models must be placed in aligned memory that the Bergamot wasm module has access
   * to. This function copies over the model blobs into this memory space.
   *
   * @param {Bergamot} bergamot
   * @param {object} languageModelFiles
   * @returns {object}
   */
  static allocateModelMemory(bergamot, languageModelFiles) {
    const results = {};

    for (const [fileType, file] of Object.entries(languageModelFiles)) {
      const alignment = MODEL_FILE_ALIGNMENTS[fileType];
      if (!alignment) {
        throw new Error(`Unknown file type: "${fileType}"`);
      }

      const alignedMemory = new bergamot.AlignedMemory(
        file.buffer.byteLength,
        alignment
      );

      alignedMemory.getByteArrayView().set(new Uint8Array(file.buffer));
      file.buffer = null; // it is in the wasm heap now

      results[fileType] = alignedMemory;
    }

    return results;
  }

  /**
   * Initialize the Bergamot translation engine. It is a wasm compiled version of the
   * Marian translation software. The wasm is delivered remotely to cut down on binary size.
   *
   * https://github.com/mozilla/bergamot-translator/
   *
   * @param {ArrayBuffer} wasmBinary
   * @returns {Promise<Bergamot>}
   */
  static initializeWasm(wasmBinary) {
    return new Promise((resolve, reject) => {
      const bergamot = loadBergamot({
        // Start with 40MiB initial memory. This value is arbitrary, but we have observed
        // through performance testing that starting small and allowing the buffer to grow
        // results in less memory usage than unintentionally overshooting the initial allocation.
        INITIAL_MEMORY: 41_943_040,
        print() {},
        onAbort() {
          reject(new Error("Error loading Bergamot wasm module."));
        },
        onRuntimeInitialized: async () => {
          // Await at least one microtask so that the captured `bergamot` variable is
          // fully initialized.
          await Promise.resolve();
          resolve(bergamot);
        },
        wasmBinary,
      });
    });
  }

  /**
   * Generate a config for the Marian translation service. It requires specific whitespace.
   *
   * https://marian-nmt.github.io/docs/cmd/marian-decoder/
   *
   * @param {Record<string, string>} config
   * @returns {string}
   */
  static generateTextConfig(config) {
    const indent = "            ";
    let result = "\n";

    for (const [key, value] of Object.entries(config)) {
      result += `${indent}${key}: ${value}\n`;
    }

    return result + indent;
  }

  /**
   * JS objects need to be translated into wasm objects to configure the translation engine.
   *
   * @param {Bergamot} bergamot
   * @param {string} sourceText
   * @param {boolean} isHTML
   * @returns {{ messages: Bergamot["VectorString"], options: Bergamot["VectorResponseOptions"] }}
   */
  static getTranslationArgs(bergamot, sourceText, isHTML) {
    const messages = new bergamot.VectorString();
    const options = new bergamot.VectorResponseOptions();

    // Empty paragraphs break the translation.
    if (sourceText) {
      messages.push_back(sourceText);
      options.push_back({
        qualityScores: false,
        alignment: true,
        html: isHTML,
      });
    }

    return { messages, options };
  }
}
