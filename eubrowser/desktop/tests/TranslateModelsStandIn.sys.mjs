/* A list of languages for the translator that comes from nowhere, for translate_browser_test.py and
 * translate_site_test.py. Never part of an install.
 *
 * Firefox takes the languages it can translate from Mozilla's settings server. The list it carries in its own
 * files is only a start: the engine of 2026-12 (162) wants models of version 3 and carries the records of versions
 * 1 and 2, so a new profile that cannot reach Mozilla has no language at all ("Unable to retrieve the translation
 * models"), and a test that needs the list would have to ask Mozilla for it. No test may. So the test hands the
 * translator a made-up list through Firefox's own door for its tests (applyTestingMocks): records that name pairs
 * of languages and no file. Nothing can be translated with them, and nothing is: these tests look at which
 * languages are chosen, never at a translation. */

import { TranslationsParent } from "resource://gre/actors/TranslationsParent.sys.mjs";
import { RemoteSettings } from "resource://services-settings/remote-settings.sys.mjs";

const OTHERS = ["de", "fr", "es", "it", "nl", "pl", "pt", "sv", "cs", "ja"]; // each to and from English, as Mozilla's are

export async function standInModels() {
  const version = TranslationsParent.LANGUAGE_MODEL_MAJOR_VERSION_MAX + ".0";
  const records = [];
  for (const other of OTHERS) {
    for (const [from, to] of [[other, "en"], ["en", other]]) {
      for (const fileType of ["model", "lex", "vocab"]) {
        const name = `${fileType}.${from}${to}.made-up`;
        records.push({ id: `eu-test-${fileType}-${from}-${to}`, name, sourceLanguage: from, targetLanguage: to, fromLang: from, toLang: to,
                       fileType, version, last_modified: Date.now(), schema: Date.now() });
      }
    }
  }
  const client = async (name, rows) => {
    const c = RemoteSettings(name);
    c.verifySignature = false;
    await c.db.clear();
    await c.db.importChanges({}, Date.now(), rows);
    return c;
  };
  TranslationsParent.clearCache();
  TranslationsParent.applyTestingMocks({
    useMockedTranslator: false, // whether this computer can translate at all stays Firefox's own finding
    translationModelsRemoteClient: await client("eu-test-translations-models", records),
    translationsWasmRemoteClient: await client("eu-test-translations-wasm", []),
  });
  return (await TranslationsParent.getSupportedLanguages()).sourceLanguages.length;
}
