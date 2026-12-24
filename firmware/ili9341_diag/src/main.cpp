#include <Arduino.h>
#include <SPI.h>
#include <initializer_list>

// MSP2807, four-wire SPI. SDO on GPIO17.
constexpr int CS=10, DC=13, RST=16, BL=18, CLK=12, MOSI_PIN=11;
constexpr int W=320, H=240, KEY=0;
constexpr uint16_t cyan=0x97ff;
static uint8_t row[W*2];

#include <driver/gpio.h>
constexpr int RD=17;
bool soft=true;
uint8_t tx(uint8_t v){
  if(!soft) return SPI.transfer(v);
  uint8_t b=0;
  for(int bit=7;bit>=0;--bit){
    digitalWrite(MOSI_PIN,(v>>bit)&1);
    delayMicroseconds(3);
    digitalWrite(CLK,1);
    delayMicroseconds(3);
    b=(b<<1)|digitalRead(RD);
    digitalWrite(CLK,0);
  }
  return b;
}
void start(uint8_t op){
  digitalWrite(CS,LOW); digitalWrite(DC,LOW);
  tx(op); digitalWrite(DC,HIGH);
}
void cmd(uint8_t op,std::initializer_list<uint8_t> bytes={}){
  start(op); for(auto b:bytes)tx(b);
  if(op!=0x2c)digitalWrite(CS,HIGH);
}
void probe(const char* phase){
  for(auto pull:{GPIO_PULLUP_ONLY,GPIO_PULLDOWN_ONLY}){
    gpio_set_pull_mode(GPIO_NUM_17,pull);
    delay(2);
    Serial.printf("%s %s %s idle=%d",soft?"SW":"HW",phase,pull==GPIO_PULLUP_ONLY?"UP":"DN",digitalRead(RD));
    for(int reg:{0xd3,0x04,0x0a,0x0b,0x0c}){
      start(reg);Serial.printf(" %02X:",reg);
      for(int i=0;i<(reg>0x10||reg==4?5:2);i++)Serial.printf("%02X",tx(0));
      digitalWrite(CS,HIGH);
    }
    Serial.println();
  }
  gpio_set_pull_mode(GPIO_NUM_17,GPIO_FLOATING);
}
void resetPanel(){
  digitalWrite(RST,HIGH);delay(50);digitalWrite(RST,LOW);delay(60);
  digitalWrite(RST,HIGH);delay(200);
}
void initPanel(){
  cmd(0x01);delay(180);
  // LCDWIKI_SPI ILI9341 register profile, then landscape.
  cmd(0xf6,{1,1,0}); cmd(0xcf,{0,0x81,0x30});
  cmd(0xed,{0x64,3,0x12,0x81});cmd(0xe8,{0x85,0x10,0x78});
  cmd(0xcb,{0x39,0x2c,0,0x34,2});cmd(0xf7,{0x20});cmd(0xea,{0,0});
  cmd(0xb0,{0});cmd(0xb4,{0});cmd(0xc0,{0x21});cmd(0xc1,{0x11});
  cmd(0xc5,{0x3f,0x3c});cmd(0xc7,{0xb5});cmd(0x36,{0x88});
  cmd(0x3a,{0x55});cmd(0xb1,{0,0x1b});cmd(0x36,{0x48});
  cmd(0xf2,{0});cmd(0x26,{1});
  cmd(0xe0,{15,38,36,11,14,9,84,168,70,12,23,9,15,7,0});
  cmd(0xe1,{0,25,27,4,16,7,42,71,57,3,6,6,48,56,15});
  cmd(0xb7,{7});cmd(0x11);delay(160);cmd(0x29);delay(60);
  probe("portrait");cmd(0x36,{0x28});probe("landscape");
}
void rect(int x,int y,int w,int h,uint16_t color){
  if(x<0||y<0||w<1||h<1||x+w>W||y+h>H) return;
  int r=x+w-1,b=y+h-1;
  digitalWrite(CS,LOW);
  cmd(0x2A,{uint8_t(x>>8),uint8_t(x),uint8_t(r>>8),uint8_t(r)});
  cmd(0x2B,{uint8_t(y>>8),uint8_t(y),uint8_t(b>>8),uint8_t(b)});
  cmd(0x2C);
  for(int i=0;i<w;i++){row[2*i]=color>>8;row[2*i+1]=color&255;}
  while(h--) SPI.writeBytes(row,2*w);
  digitalWrite(CS,HIGH);
}

void test(){
  SPI.beginTransaction(SPISettings(1000000,MSBFIRST,SPI_MODE0));
  for(uint16_t c:{0xf800,0x07e0,0x001f,0xffff}){
    Serial.printf("RGB565 %04X\n",c);
    rect(0,0,W,H,c); digitalWrite(BL,HIGH); delay(850);
  }
  rect(0,0,W,H,0);
  rect(0,0,W,1,0xffff);rect(0,H-1,W,1,0xffff);
  rect(0,0,1,H,0xffff);rect(W-1,0,1,H,0xffff);
  rect(3,3,16,16,0xf800);rect(301,3,16,16,0x07e0);
  rect(3,221,16,16,0x001f);rect(301,221,16,16,0xffff);
  rect(0,67,320,106,cyan);rect(2,69,316,102,0);
  for(int i=0;i<8;++i){
    int x=27+i*38;
    for(int j=-14;j<=14;++j){
      int half=28/(abs(j)+2)-1;
      rect(x-half,120+j,2*half+1,1,cyan);
    }
  }
  SPI.endTransaction();
  Serial.println("Pattern sent. Check panel visually. Tap BOOT to repeat.");
}
void setup(){
  Serial.begin(115200);pinMode(KEY,INPUT_PULLUP);
  for(int p:{BL,CS,DC,RST,CLK,MOSI_PIN})pinMode(p,OUTPUT);
  digitalWrite(CS,HIGH);digitalWrite(RST,HIGH);digitalWrite(CLK,LOW);
  pinMode(RD,INPUT);
  Serial.println("Magic v2 diagnostic");
  for(int k=0;k<2;k++){
    digitalWrite(BL,LOW);delay(400);digitalWrite(BL,HIGH);delay(400);
  }
  resetPanel();probe("reset");initPanel();
  cmd(0x2a,{0,0,1,63});cmd(0x2b,{0,0,0,15});cmd(0x2c);
  for(int i=0;i<5120;i++){tx(0xf8);tx(0);}
  digitalWrite(CS,HIGH);delay(1200);
  soft=false;SPI.begin(CLK,RD,MOSI_PIN,-1);
  SPI.beginTransaction(SPISettings(1000000,MSBFIRST,SPI_MODE0));
  probe("afterSW");resetPanel();probe("reset");initPanel();
  SPI.endTransaction();test();
}
void loop(){
  static bool pressed=false;
  if(!digitalRead(KEY)) pressed=true;
  else if(pressed){pressed=false;test();}
  delay(35);
}

