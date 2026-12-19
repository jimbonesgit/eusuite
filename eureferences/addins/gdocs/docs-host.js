/* eureferences for Google Docs: what the pane (pane.js) asks of the document, through Code.gs's functions
 * (google.script.run). Docs keeps no fields, so a citation goes in as text and there is no live list or live restyle
 * here (euHost.live false): the pane then offers the check's corrections in the chosen style instead. */
(function () {
	'use strict';
	function call(name) {
		var args = Array.prototype.slice.call(arguments, 1);
		return new Promise(function (resolve, reject) {
			var run = google.script.run.withSuccessHandler(resolve).withFailureHandler(function (e) { reject(e instanceof Error ? e : new Error(String((e && e.message) || e))); });
			run[name].apply(run, args);
		});
	}
	window.euHost = {
		live: false,
		lang: function () { return navigator.language || ''; },
		read: function () { return call('euRead'); },
		select: function (spot) { return call('euSelect', spot); },
		replace: function (spot, runs) { return call('euReplace', spot, runs); },
		cite: function (a) { return call('euCite', a.shown); },
		restyle: function () { return Promise.resolve({ written: 0 }); },
		insertList: function () { return Promise.resolve({ live: false }); }
	};
})();
