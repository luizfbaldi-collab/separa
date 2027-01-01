"""Mede quanto o app leva para abrir cada tipo de arquivo no editor."""
import json, subprocess, sys, time, urllib.request, re, websocket
P = 'app.clonavoz'; V = sys.argv[1]
sh = lambda c: subprocess.run(['adb', 'shell', c], capture_output=True, text=True).stdout.strip()
def ev(js):
    ws.send(json.dumps({'id': 1, 'method': 'Runtime.evaluate', 'params': {'expression': js, 'returnByValue': True}}))
    while True:
        r = json.loads(ws.recv())
        if r.get('id') == 1: return r['result']['result'].get('value')
import glob, os
fs = sorted(glob.glob('testes/abrir/*'))
for f in fs: subprocess.run(['adb', 'push', f, '/storage/emulated/0/Music/'], capture_output=True)
sh('content call --uri content://media/ --method scan_volume --arg external_primary'); time.sleep(4)
q = sh('content query --uri content://media/external/file --projection _id:_display_name')
sh(f'am force-stop {P}'); sh(f'am start -W -n {P}/.MainActivity'); time.sleep(6)
subprocess.run(['adb', 'forward', 'tcp:9222', 'localabstract:webview_devtools_remote_' + sh('pidof ' + P)])
ws = websocket.create_connection(json.load(urllib.request.urlopen('http://localhost:9222/json'))[0]['webSocketDebuggerUrl'], suppress_origin=True)
for f in fs:
    n = os.path.basename(f); i = re.findall(r'_id=(\\d+), _display_name=' + re.escape(n), q)
    if not i: print('ABRIR', V, n, 'nao indexado'); continue
    ev("go('vozes')"); u = f'content://media/external/file/{i[-1]}'; t = time.time()
    sh(f'su 2000 am start -a android.intent.action.SEND -d {u} -t audio/mpeg --eu android.intent.extra.STREAM {u} --grant-read-uri-permission -n {P}/.MainActivity')
    r = 'NAO ABRIU em 150 s'
    while time.time() - t < 150:
        if ev('tab==="editar" && !!ED'): r = 'abriu %.1f s de audio em %.1f s' % (ev('ED.full'), time.time() - t); break
        if ev("!document.getElementById('err').hidden"): r = 'ERRO ' + ev("document.getElementById('err').textContent"); break
        time.sleep(.3)
    print('ABRIR', V, n.ljust(18), r, '| pid', sh('pidof ' + P), flush=True)
