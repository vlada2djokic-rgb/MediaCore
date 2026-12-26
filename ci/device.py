"""Run on a disposable CI emulator. Use visible text, not fixed coordinates."""
import re,subprocess,time,xml.etree.ElementTree as ET
def adb(*cmd):
    return subprocess.check_output(['adb',*cmd],text=True,errors='replace',timeout=35)
def shell(*cmd):return adb('shell',*cmd)
package='rs.mediacore.mobile.fdroidtest'
def launch():
    print(shell('am','start','-W','-n',package+'/rs.mediacore.alpha.Main'))
def wait_text(text,tap=False):
    labels=[]
    for _ in range(10):
        time.sleep(1)
        # On a cold boot the launcher may not yet provide an accessibility tree.
        try:
            result=shell('uiautomator','dump','/sdcard/ui.xml')
            if 'dumped to' not in result:
                continue
            tree=ET.fromstring(shell('cat','/sdcard/ui.xml'))
        except (subprocess.CalledProcessError,subprocess.TimeoutExpired,ET.ParseError):
            continue
        labels=[n.get('text') or n.get('content-desc','') for n in tree.iter()]
        if "Pixel Launcher isn't responding" in labels:
            node=next(n for n in tree.iter() if n.get('text')=='Close app')
            l,t,r,b=map(int,re.findall(r'\d+',node.attrib['bounds']))
            shell('input','tap',str((l+r)//2),str((t+b)//2))
            time.sleep(3)
            launch()
            continue
        for n in tree.iter():
            if text in (n.get('text'),n.get('content-desc')):
                if tap:
                    l,t,r,b=map(int,re.findall(r'\d+',n.attrib['bounds']))
                    shell('input','tap',str((l+r)//2),str((t+b)//2))
                print("Found",text,flush=True)
                return
    raise AssertionError((text,labels))
def playing():
    for _ in range(12):
        s=shell('dumpsys','media_session')
        if package in s and re.search(r'state=(?:PLAYING|3\b)',s,re.I):
            print("Playing",flush=True)
            return
        time.sleep(.5)
    raise AssertionError(s[:4000])
time.sleep(25)
shell('input','keyevent','KEYCODE_WAKEUP')
shell('wm','dismiss-keyguard')
launch()
wait_text('Pusti',True)
playing()
shell('input','keyevent','KEYCODE_HOME')
time.sleep(2)
playing()
launch()
wait_text('Biblioteka',True)
wait_text('Aurora')
wait_text('Preuzimanja',True)
wait_text('Samo Wi-Fi')
shell('am','force-stop',package)
launch()
wait_text('Pusti')
wait_text('Podešavanja',True)
wait_text('Dynamic Wave')
wait_text('Spectrum')
wait_text('Mirror')
wait_text('Statični talas')
print('Android smoke checks passed')
