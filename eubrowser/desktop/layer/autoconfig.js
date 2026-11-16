// Points Firefox at eubrowser.cfg (beside the firefox binary). Nothing else belongs here.
pref("general.config.filename", "eubrowser.cfg");
pref("general.config.obscure_value", 0);
// eubrowser.cfg runs with the browser's own rights (not Firefox's config
// sandbox), so it can load the layer's eulock module (filling logins from
// eulock — Jim, 2026-11-15). Firefox honours this only from this file in
// the install folder; on release builds the sandbox is the default
// (extensions/pref/autoconfig/src/nsReadConfig.cpp). Nothing new is exposed:
// whoever can write this folder can already replace the browser itself.
pref("general.config.sandbox_enabled", false);
