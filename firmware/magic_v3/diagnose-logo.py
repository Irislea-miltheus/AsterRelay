import pathlib, subprocess, serial, serial.tools.list_ports, sys
root = pathlib.Path.home() / '.platformio/packages/toolchain-xtensa-esp32s3/bin'
ok = True
for tool in ['g++','objcopy','gcc','as','ld']:
    exe = root / ('xtensa-esp32s3-elf-'+tool+'.exe')
    try:
        print(tool, subprocess.check_output([exe,'--version'],timeout=10).splitlines()[0].decode(errors='replace'))
    except OSError as e:
        print(tool, 'Windows error', e.winerror)
        ok = False
    except subprocess.SubprocessError as e:
        print(tool, e)
        ok = False
print('USB serial:', [p.device for p in serial.tools.list_ports.comports() if p.device=='COM7'])
try:
    with serial.Serial('COM7',115200,timeout=1):
        print('COM7 OPEN OK')
except serial.SerialException as e:
    print('COM7 OPEN FAILED',e)
if not ok:
    sys.exit(1)
if '--build' in sys.argv:
    print('Building only, no flash write',flush=True)
    sys.exit(subprocess.call([sys.executable,'-m','platformio','run','-e','yd_s3']))
