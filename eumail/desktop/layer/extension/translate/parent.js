/* eumail's family door reaches eumail's own translator, which lives in the program itself and not in an extension's page. */
"use strict";

/* global ExtensionAPI, ChromeUtils */
this.eumailTranslate = class extends ExtensionAPI {
  getAPI() {
    const translate = () => ChromeUtils.importESModule("resource://eumail-ui/EumailTranslate.sys.mjs");
    return {
      eumailTranslate: {
        ask: (text, sample, asked) => translate().ask(text, sample, asked),
        never: async language => { translate().neverFrom(language); },
      },
    };
  }
};
