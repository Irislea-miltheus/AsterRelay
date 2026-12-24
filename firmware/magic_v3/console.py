"""Local interactive serial console. No automatic device writes on connect."""
import serial, time
with serial.Serial('COM7',115200,timeout=.2) as port:
    time.sleep(2.5)
    port.reset_input_buffer()
    print('Magic v3 | 回车触发，+正文 新增，-序号 删除，L 列表，I 待机，Q 退出')
    def ask(command):
        port.write((command+'\n').encode())
        until=time.monotonic()+3
        while time.monotonic()<until:
            line=port.readline().decode('utf8','replace').strip()
            if not line or line.startswith(('DONE ','GRAM ','POWER ','READY ')):continue
            print(line)
            if command!='LIST' or line.startswith('END '):return line
        return ''
    ask('LIST')
    while True:
        s=input('Magic > ').strip()
        if s.upper()=='Q':break
        if s.startswith('+'):
            ask('ADD '+s[1:].strip());ask('LIST')
        elif s.startswith('-') and s[1:].isdigit():
            if input('确认删除第 '+s[1:]+' 条？输入 y 确认：').lower()=='y':
                ask('DEL '+s[1:]);ask('LIST')
        elif s.upper() in ('L','I',''):ask({'L':'LIST','I':'IDLE','':'NEXT'}[s.upper()])
