"""Usa a tela do app no Android emulado: abre um audio, corta, clona e converte."""
import json, subprocess, time, urllib.request, re
import websocket
P = 'app.clonavoz'
sh = lambda c: subprocess.run(['adb', 'shell', c], capture_output=True, text=True).stdout.strip()
def wait(js, n=60):
    for _ in range(n * 2):
        if ev(js): return True
        time.sleep(.5)
    raise SystemExit('EDITOR FALHOU esperando ' + js + ' | erro: ' + str(ev("document.getElementById('err').textContent")))
def ev(js):
    ws.send(json.dumps({'id': 1, 'method': 'Runtime.evaluate', 'params': {'expression': js, 'returnByValue': True}}))
    while True:
        r = json.loads(ws.recv())
        if r.get('id') == 1:
            if 'exceptionDetails' in r['result']: raise SystemExit('EDITOR JS ' + str(r['result']['exceptionDetails'])[:400])
            return r['result']['result'].get('value')
F = '/storage/emulated/0/Music/fonte.m4a'
print(subprocess.run(['adb', 'push', 'testes/fonte.m4a', F], capture_output=True, text=True).stdout.strip()[-80:])
i = None
for c in (f'content call --uri content://media/ --method scan_volume --arg external_primary', f'content call --uri content://media/external/file --method scan_file --arg {F}', f'am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d file://{F}'):
    print(c.split()[-1], sh(c + ' 2>&1')[-150:]); time.sleep(4)
    q = sh('content query --uri content://media/external/audio/media --projection _id:_display_name 2>&1'); m = re.findall(r'_id=(\d+), _display_name=fonte', q)
    if m: i = m[-1]; break
if not i: raise SystemExit('EDITOR sem arquivo: ' + q[-300:])
send = lambda: print(sh(f'su 2000 am start -a android.intent.action.SEND -d content://media/external/audio/media/{i} -t audio/mp4 --eu android.intent.extra.STREAM content://media/external/audio/media/{i} --grant-read-uri-permission -n {P}/.MainActivity')[-120:])
send(); time.sleep(6)
subprocess.run(['adb', 'forward', 'tcp:9222', 'localabstract:webview_devtools_remote_' + sh('pidof ' + P)])
ws = websocket.create_connection(json.load(urllib.request.urlopen('http://localhost:9222/json'))[0]['webSocketDebuggerUrl'], suppress_origin=True)
click = lambda k: ev(f"document.getElementById('{k}').click()")
wait('tab==="editar" && !!ED'); total = ev('ED.full'); print('EDITOR abriu, %.1f s, picos %d' % (total, ev('ED.peaks.length')))
ev('ED.a=2;ED.b=4;drawEdit()'); click('ddel'); ev('ED.a=1;ED.b=11;drawEdit()'); click('dplay'); wait('!!playing && N.tick()>=0', 15); print('EDITOR ouvir trecho ok'); click('dplay')
n = ev('voices().length'); click('dclone'); wait('tab==="nova"'); ev("document.getElementById('vname').value='Cortada';document.getElementById('ok').checked=true;ready()"); click('vsave')
wait(f'voices().length==={n + 1}'); s = ev('voices()[0].seconds'); print('EDITOR voz guardada com %.2f s (marcados 10)' % s); assert 9 < s < 10.3
send(); wait('tab==="editar" && !!ED'); ev('ED.a=3;ED.b=9;drawEdit()'); click('dconv'); wait('tab==="criar" && mode==="audio" && !!src')
k = ev('JSON.parse(N.list("audios")).length'); click('go'); wait(f'JSON.parse(N.list("audios")).length==={k + 1}', 120)
s = ev('JSON.parse(N.list("audios"))[0].seconds'); print('EDITOR convertido com %.2f s (marcados 6)' % s); assert 5.8 < s < 6.2
v = ev('voices()[0].id'); ev(f"dropSrc();from='vozes';vedit='{v}';src='x';go('editar',true);N.loadVoice('{v}')"); wait('!!ED'); ev('ED.a=0;ED.b=7;drawEdit()'); click('dsave'); click('syes'); wait('tab==="vozes"')
s = ev('voices()[0].seconds'); print('EDITOR voz recortada com %.2f s (marcados 7)' % s); assert 6.9 < s < 7.1
print('EDITOR TUDO CERTO, cache:', sh(f'ls /data/data/{P}/cache | grep -c trecho'))
# 1.10
