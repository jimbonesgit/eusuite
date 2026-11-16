#!/usr/bin/env bash
# Runs a list of searches in the real app on the baked layer and prints, per search:
# time, answers / all, the first rows with their tier, and the leading chips.
# usage: tests/battery.sh '<lat>,<lon>,<zoom>' 'query one' 'query two' …
cd "$(dirname "$0")/.."; VIEW="$1"; shift
tests/harness.sh start "web/index.html#v=$VIEW"; sleep 10
QS=$(python3 -c 'import json,sys; print(json.dumps(sys.argv[1:]))' "$@")
CDP_PORT=9340 CDP_TIMEOUT=300 tests/cdp.py "(async()=>{const sleep=ms=>new Promise(r=>setTimeout(r,ms)); const a=window.__eumaps.app; await sleep(3000); const q=document.querySelector('#q'); const run=async(t)=>{q.value=t; q.dispatchEvent(new Event('input',{bubbles:true})); await sleep(480); const t0=performance.now(); window.__eumaps.runSearch(); const ms=Math.round(performance.now()-t0); return t+' | '+ms+'ms | '+document.querySelector('#count').textContent+' of '+a.results.length+' | '+a.results.slice(0,5).map(r=>r.place.name+'['+(r.place.cuisines.join('/')||r.place.kind)+']t'+r.tier).join('; ')+' | chips: '+[...document.querySelectorAll('#chips .chip')].slice(0,6).map(c=>c.textContent.replace(/[●○]+/,' ')).join(', ')+(a.parsed.unknown.length?' | UNKNOWN '+a.parsed.unknown.join(','):'')}; const out=['places '+a.places.size+' · tz '+a.tz+' · '+document.querySelector('#count').textContent]; for(const t of $QS) out.push(await run(t)); return out.join('\n')})()"
tests/harness.sh stop
