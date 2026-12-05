import {ev,done} from './cdp.mjs';
const st=k=>ev(`app.map.stateChangeHandler.getItemValue('${k}')`);
console.log(JSON.stringify({dialogs:await ev(`[...document.querySelectorAll('.jsdialog-window, .ui-dialog, [id*="paste_special"], .jsdialog-container')].filter(e=>e.offsetParent).map(e=>e.id||e.className).join(',')`), bold:await st('.uno:Bold'), font:await st('.uno:CharFontName')}));
done();
