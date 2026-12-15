// Opens a sealed page (docs/EUSAFE_FORMAT.md §20) with the page's OWN script, run by node's WebCrypto: the
// script element is taken out of the file as text and run with no document, so only its opening function
// exists; nothing else of node is given to it (no network, no files).
//   node outsider_open.mjs <page.html> <code words…>      prints the opened JSON; exit 3 when it does not open
import { readFileSync } from 'node:fs';
import { webcrypto } from 'node:crypto';
import vm from 'node:vm';

const html = readFileSync(process.argv[2], 'utf8');
const code = process.argv.slice(3).join(' ');
const main = /<script id="main">([\s\S]*?)<\/script>/.exec(html);
const sealed = /<script type="application\/json" id="sealed">([\s\S]*?)<\/script>/.exec(html);
if (!main || !sealed) { console.error('not a sealed page'); process.exit(2); }
const ctx = vm.createContext({ crypto: webcrypto, TextEncoder, TextDecoder, atob, Uint8Array, JSON, String, Error });
vm.runInContext(main[1] + '\nglobalThis.__open = openSealed;', ctx);
try {
  const out = await ctx.__open(JSON.parse(sealed[1]), code);
  process.stdout.write(JSON.stringify(out));
} catch (e) {
  console.error('does not open: ' + (e && e.name));
  process.exit(3);
}
