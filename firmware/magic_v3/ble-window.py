"""Open the v5 pairing window without completing or skipping an active instruction."""
import sys
import time
import serial

def main():
    port = sys.argv[1] if len(sys.argv) > 1 else "COM7"
    with serial.Serial(port, 115200, timeout=0.15) as device:
        device.dtr = False
        device.rts = False
        time.sleep(1.2)
        end = time.monotonic() + 40
        while time.monotonic() < end:
            device.write(b"BLE ON\n")
            until = time.monotonic() + 1.5
            while time.monotonic() < until:
                line = device.readline().decode(errors="replace").strip()
                if line.startswith(("BLE OPEN ", "BLE CONNECTED ", "BLE ONLINE ")):
                    print("蓝牙已开启，请用 App 连接。首次请求配对时终端才显示配对码。")
                    return
                if line == "BUSY":
                    time.sleep(0.6)
                    break
                if line in ("UNKNOWN", "BLE NO_MEMORY"):
                    raise SystemExit("请检查 v5 固件版本和设备内存。")
        raise SystemExit("未能开启蓝牙，请检查串口或等待终端播放完毕。")

if __name__ == "__main__":
    try:
        main()
    except serial.SerialException as exc:
        raise SystemExit("请关闭其他串口工具并检查连接。"+str(exc))
