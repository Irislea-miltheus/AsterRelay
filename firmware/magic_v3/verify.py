import serial,time
s=serial.Serial("COM7",115200,timeout=.15)
def wait(prefix,seconds=6):
    t=time.monotonic()+seconds
    while time.monotonic()<t:
        x=s.readline().decode(errors='replace').strip()
        if x.startswith(('GRAM','READY','CHECK','DONE','START','BUSY','POWER','SAVE','INVALID','Guru','panic')):print(x,flush=True)
        if x.startswith(prefix):return x
    raise RuntimeError(prefix)
def reset():
    s.dtr=False;s.rts=True;time.sleep(.2);s.reset_input_buffer();s.rts=False
    return wait("READY")
def send(cmd):s.write((cmd+'\n').encode())
def check():
    send('CHECK');return wait("CHECK")
def listing():
    send("LIST")
    entries=[]
    for i in range(40):
        x=s.readline().decode().strip()
        if x.startswith('END'):return entries
        if x:entries.append(x.split(' ',1)[1])
    raise RuntimeError("LIST")
reset();check()
orig=listing()
assert len(orig)==6 and orig[0]=='在下一盏路灯下停三秒'
v='一二三四五六七八九十'*3+'一二三四。'
send('ADD '+v);wait('SAVED')
try:
    send('ADD '+v);wait('DUPLICATE')
    reset();assert listing()==[v]+orig
    send('TEST '+v);wait('START');send('NEXT');wait('BUSY')
    assert 'chars=33 ' in wait('DONE',10);check()
    assert 'chars=2 ' in wait('DONE',12);check()
finally:
    if listing()==[v]+orig:
        send('DEL 1');wait('SAVED')
reset();assert listing()==orig
send('TEST '+orig[0]);wait('START');wait('DONE',10);check()
send('IDLE');wait('IDLE');check()
print('PASS library, persistence, busy, pages, test, restore')
s.close()
