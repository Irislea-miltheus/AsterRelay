from pathlib import Path
from hashlib import sha256
import argparse, subprocess, sys, tempfile
from datetime import datetime

ROOT = Path(__file__).resolve().parent
BUILD = ROOT / '.pio/build/yd_s3'
TOOL = Path.home()/'.platformio/packages/tool-esptoolpy/esptool.py'
SIZE = 0x640000
PART = 'bd0f7954aca2ef7d925ee21aaa1f3dc8822d1d6ce5cbbd26a135e5886bfff6ce'

def require(ok, text):
    if not ok:
        raise SystemExit(text)

def digest(data):
    return sha256(data).hexdigest()

def flash(port, restore=None):
    def esp(*args):
        subprocess.run([sys.executable,str(TOOL),'--chip','esp32s3','--port',port,
                        '--baud','460800','--after','no_reset',*map(str,args)],check=True)
    image = restore or BUILD/'firmware.bin'
    data = image.read_bytes()
    require(24 < len(data) <= SIZE and data[0]==0xe9 and data[12:14]==b'\x09\x00','Bad S3 image')
    if restore:
        require(len(data)==SIZE and digest(data)==restore.with_suffix('.sha256').read_text().strip(),'Backup mismatch')
    else:
        require(digest((BUILD/'partitions.bin').read_bytes())==PART,'Unexpected build layout')
    with tempfile.TemporaryDirectory() as tmp:
        check = Path(tmp)/'part.bin'
        esp('read_flash','0x8000','0xC00',check)
        require(digest(check.read_bytes())==PART,'Partition mismatch. No write.')
        folder=ROOT/'backups'
        folder.mkdir(exist_ok=True)
        bak=folder/(datetime.now().strftime('%Y%m%d-%H%M%S-%f')+'-app0.bin')
        esp('read_flash','0x10000',hex(SIZE),bak)
        old=bak.read_bytes()
        require(len(old)==SIZE and old[0]==0xe9 and old[12:14]==b'\x09\x00','Invalid backup. No write.')
        bak.with_suffix('.sha256').write_text(digest(old))
        print('Previous app saved:',bak,flush=True)
        esp('write_flash','0x10000',image)
        esp('verify_flash','0x10000',image)
        print('Verified. Unplug USB before wiring.')

if __name__=='__main__':
    parser=argparse.ArgumentParser()
    parser.add_argument('port')
    parser.add_argument('--restore',type=Path)
    parser.add_argument('--write-app0',action='store_true',required=True)
    args=parser.parse_args()
    flash(args.port,args.restore)
