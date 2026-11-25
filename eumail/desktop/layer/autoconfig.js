// Points Thunderbird at eumail.cfg (beside the thunderbird binary). Nothing else belongs here.
pref("general.config.filename", "eumail.cfg");
pref("general.config.obscure_value", 0);
// eumail.cfg runs with the program's own rights (not the config sandbox), as
// eubrowser's does, so it can load eumail's own module (layer/ui: the name
// and mark, the gear, the ✕ over a mail…). Thunderbird honours this only
// from this file in the install folder. Nothing new is exposed: whoever can
// write this folder can already replace the program itself.
pref("general.config.sandbox_enabled", false);
