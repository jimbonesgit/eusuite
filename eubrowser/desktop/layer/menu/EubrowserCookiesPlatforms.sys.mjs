/* This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not
 * distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 *
 * The large consent platforms, as rules eubrowser's reader runs (EubrowserCookiesRun.sys.mjs). Written for eubrowser
 * after the handlers DuckDuckGo's autoconsent keeps as code (https://github.com/duckduckgo/autoconsent, MPL-2.0,
 * lib/cmps/onetrust.ts, cookiebot.ts, klaro.ts, consentmanager.ts, sourcepoint-frame.ts at the commit named in
 * EubrowserCookiesRules.sys.mjs): the same selectors and the same order of tries, said as steps. Only "here",
 * "showing" and "refuse"; their "accept" parts were not carried over.
 *
 * Narrower than theirs on purpose, where theirs goes on whatever happens: a box with no way to refuse that this file
 * knows is left alone. Not carried over yet: TrustArc's older box, Evidon, UniConsent, Admiral, TikTok, Sourcepoint's
 * long way through its settings (only its "reject" and "save and exit" buttons are pressed). `textHas` / `words` is a step of eubrowser's reader, not of autoconsent.
 */
const OT_SETTINGS = [
  { if: { exists: "#onetrust-pc-btn-handler" }, then: [{ click: "#onetrust-pc-btn-handler" }], else: [{ click: ".ot-sdk-show-settings,button.js-cookie-settings" }] },
  { waitFor: "#onetrust-consent-sdk", timeout: 2000, optional: true },
  { wait: 1000 },
  { click: "#onetrust-consent-sdk input.category-switch-handler:checked,.js-editor-toggle-state:checked", all: true, optional: true },
  { wait: 1000 },
  { waitFor: ".save-preference-btn-handler,.js-consent-save", timeout: 2000 },
  { click: ".save-preference-btn-handler,.js-consent-save" },
  { waitForVisible: "#onetrust-banner-sdk", timeout: 5000, check: "none", optional: true },
];
const first = (selector, otherwise) => ({ if: { visible: selector, check: "any" }, then: [{ click: selector }], else: otherwise });

export const PLATFORMS = [
  {
    name: "OneTrust",
    here: [{ any: [{ exists: "#onetrust-banner-sdk" }, { visible: "#onetrust-pc-sdk", check: "any" }] }],
    showing: [{ visible: "#onetrust-banner-sdk,#onetrust-pc-sdk", check: "any" }],
    refuse: [
      { wait: 500 },
      // the box can be drawn before its script is ready, and a press before then is lost
      { if: { exists: "#onetrust-style" }, then: [], else: [
        { if: { exists: 'script[src*="cookielaw.org"],script[src*="otSDKStub"],script[src*="otBannerSdk"]' }, then: [{ waitFor: "#onetrust-style", timeout: 10000, optional: true }] },
      ] },
      first("#onetrust-reject-all-handler", [
        first(".ot-pc-refuse-all-handler", [
          first(".js-reject-cookies", [
            // a close button only where its words say it refuses ("continue without accepting")
            { if: { visible: ".onetrust-close-btn-handler", check: "any", textHas: ".onetrust-close-btn-handler",
                    words: ["without", "ohne", "sans", "sin ", "zonder", "senza", "refuse", "decline", "reject", "ablehnen"] },
              then: [{ click: ".onetrust-close-btn-handler" }], else: [
              // no refusal and no settings: the box is hidden
              { if: { exists: "#onetrust-pc-btn-handler,.ot-sdk-show-settings,button.js-cookie-settings" }, then: OT_SETTINGS, else: [{ hide: "#onetrust-consent-sdk,#onetrust-banner-sdk" }] },
            ] },
          ]),
        ]),
      ]),
    ],
  },
  {
    name: "Cookiebot",
    here: [{ exists: '#CybotCookiebotDialog,script#Cookiebot,script[src*="consent.cookiebot.com"],script[src*="consent.cookiebot.eu"]' }],
    showing: [{ eval: "EVAL_COOKIEBOT_2" }],
    refuse: [
      first("#CybotCookiebotDialogBodyLevelButtonLevelOptinDeclineAll", [
        { wait: 500 },
        { eval: "EVAL_COOKIEBOT_3" },
        { wait: 1000 },
        { eval: "EVAL_COOKIEBOT_4" },
        { if: { visible: "#CybotCookiebotDialogBodyButtonDecline" }, then: [{ click: "#CybotCookiebotDialogBodyButtonDecline" }] },
      ]),
    ],
  },
  {
    name: "Klaro",
    here: [{ exists: ".klaro > .cookie-modal,.klaro > .cookie-notice" }],
    showing: [{ visible: ".klaro > .cookie-notice,.klaro > .cookie-modal", check: "any" }],
    refuse: [{ any: [{ eval: "EVAL_KLARO_TRY_API_OPT_OUT" }, { click: ".klaro .cn-decline" }] }],
  },
  {
    name: "consentmanager",
    here: [{ exists: "#cmpbox,#cmpwrapper" }],
    showing: [
      { any: [{ visible: "#cmpbox", check: "any" }, { visible: ["#cmpwrapper", "#cmpbox"], check: "any" }] },
      // never where refusing costs money (its own pay-or-consent wall, or contentpass's)
      { eval: "EVAL_CONSENTMANAGER_NO_PUR" },
      { eval: "EVAL_CONSENTMANAGER_NO_CONTENTPASS" },
    ],
    refuse: [
      { wait: 500 },
      { if: { eval: "EVAL_CONSENTMANAGER_1" }, then: [{ eval: "EVAL_CONSENTMANAGER_3", optional: true }], else: [
        { if: { exists: ".cmpboxbtnno" }, then: [{ click: ".cmpboxbtnno" }], else: [
          { if: { exists: ".cmpwelcomeprpsbtn" },
            then: [{ click: ".cmpwelcomeprpsbtn > a[aria-checked=true]", all: true, optional: true }, { click: ".cmpboxbtnsave" }],
            else: [
              { click: ".cmpboxbtncustom" },
              { waitFor: ".cmptblbox", timeout: 2000 },
              { click: ".cmptdchoice > a[aria-checked=true]", all: true, optional: true },
              { click: ".cmpboxbtnyescustomchoices" },
              { hide: "#cmpwrapper,#cmpbox", optional: true },
            ] },
        ] },
      ] },
    ],
  },
  {
    name: "Sourcepoint",
    main: true, frame: true,
    // its box is a page of its own in a frame, known by its address
    url: "^https?://[^/]+/(index\\.html|us_pm/index\\.html)\\?(.*&)?(message_id|requestUUID|consentUUID)=",
    here: [{ exists: "html" }],
    showing: [
      { waitFor: ".sp_choice_type_11,.sp_choice_type_12,.sp_choice_type_13,.sp_choice_type_ACCEPT_ALL,.sp_choice_type_SAVE_AND_EXIT", timeout: 2000 },
      // never where refusing costs money (the "pay" button)
      { exists: ".sp_choice_type_9", negated: true },
    ],
    refuse: [
      { wait: 500 },
      { if: { visible: ".sp_choice_type_SE", check: "any" },
        then: [
          { click: ["xpath///div[contains(., 'Do not share my personal information') and contains(@class, 'switch-container')]", ".pm-switch[aria-checked=false] .slider"], optional: true },
          { click: ".sp_choice_type_SE" },
        ],
        else: [{ waitForVisible: ".sp_choice_type_13", timeout: 3000 }, { click: ".sp_choice_type_13" }] },
    ],
  },
];
