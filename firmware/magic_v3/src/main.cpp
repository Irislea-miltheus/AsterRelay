#include "panel.h"
#include <Preferences.h>
#include <vector>
#include <algorithm>
#include <string>
extern const uint8_t glyphs[] asm("_binary_glyphs_bin_start");
constexpr int VH=106, VIEW_TOP=(H-VH)/2;
uint16_t frame[VH][W];
uint32_t hz=1000000;
void bus(){SPI.beginTransaction(SPISettings(hz,MSBFIRST,SPI_MODE0));}
void window(int y,int h){
  cmd(0x2a,{0,0,1,63});
  cmd(0x2b,{0,uint8_t(y),0,uint8_t(y+h-1)});
}
void push(){
  bus();window(VIEW_TOP,VH);start(0x2c);
  SPI.writeBytes((uint8_t*)frame,sizeof frame);
  digitalWrite(CS,HIGH);SPI.endTransaction();
}
// Read a known RGB565 test row as RGB666, accepting either component order.
bool verifyBus(uint32_t speed){
  uint16_t line[W];
  for(int i=0;i<W;i++)line[i]=__builtin_bswap16(uint16_t(i*4051+21));
  hz=speed;bus();window(0,1);start(0x2c);SPI.writeBytes((uint8_t*)line,sizeof line);
  digitalWrite(CS,HIGH);SPI.endTransaction();
  hz=1000000;bus();window(0,1);start(0x2e);SPI.transfer(0);
  int ok=0,rev=0;
  for(int i=0;i<W;i++){
    uint16_t c=__builtin_bswap16(line[i]);
    int r=SPI.transfer(0)>>3,g=SPI.transfer(0)>>2,b=SPI.transfer(0)>>3;
    if(g==((c>>5)&63)){ok+=(r==c>>11&&b==(c&31));rev+=(b==c>>11&&r==(c&31));}
  }
  digitalWrite(CS,HIGH);SPI.endTransaction();
  Serial.printf("GRAM %u Hz %d/%d\n",speed,std::max(ok,rev),W);
  return std::max(ok,rev)==W;
}
void panel(){
  for(int p:{BL,CS,DC,RST})pinMode(p,OUTPUT);
  digitalWrite(BL,LOW);digitalWrite(CS,HIGH);
  SPI.begin(CLK,RD,MOSI_PIN,-1);
  bus();resetPanel();initPanel();start(0x0a);int power=SPI.transfer(0);
  digitalWrite(CS,HIGH);SPI.endTransaction();
  Serial.printf("POWER %02X\n",power);
  for(uint32_t speed:{16000000u,8000000u,4000000u,1000000u})
    if(verifyBus(speed)&&verifyBus(speed)){hz=speed;break;}
  bus();window(0,H);start(0x2c);
  for(int i=0;i<H;i++)SPI.writeBytes((uint8_t*)frame[0],W*2);
  digitalWrite(CS,HIGH);SPI.endTransaction();
}
uint16_t rgb(int c){return __builtin_bswap16(((c>>8)&0xf800)|((c>>5)&0x7e0)|((c>>3)&31));}
const uint8_t* bitmap(uint16_t c){
  const uint16_t *table=(const uint16_t*)glyphs+1;
  int n=table[-1];
  const auto p=std::lower_bound(table,table+n,c);
  if(p==table+n||*p!=c)return nullptr;
  return glyphs+2+n*2+(p-table)*32;
}
using Text=std::u16string;
Text decode(const String &s){
  Text t;size_t i=0;
  while(i<s.length()){
    uint8_t a=s[i++];int k=a<128?0:a>=194&&a<=223?1:a>=224&&a<=239?2:-1;
    if(k<0||i+k>s.length())return {};
    uint16_t ch=k==0?a:a&(k==1?31:15);
    for(int j=0;j<k;j++){uint8_t b=s[i++];if((b&192)!=128)return {};ch=(ch<<6)|(b&63);}
    if((k==2&&ch<2048)||!bitmap(ch)||t.size()==100)return {};
    t+=ch;
  }
  return t;
}
void pixel(int x,int y,uint16_t c){if(unsigned(x)<W&&unsigned(y)<VH)frame[y][x]=c;}
void letter(int x,int y,uint16_t ch,uint16_t color,bool small=false){
  auto b=bitmap(ch);if(!b)return;
  for(int j=0;j<16;j++)for(int i=0;i<16;i++)
    if(b[j*2+i/8]&(128>>(i%8)))pixel(x+(small?(i-8)*7/8:i-8),y+(small?(j-8)*7/8:j-8),color);
}
void clearFrame(){
  memset(frame,0,sizeof frame);
  for(int x:{8,311})for(int y:{7,98})for(int i=0;i<9;i++){
    pixel(x+(x<160?i:-i),y,rgb(0x61c8dc));pixel(x,y+(y<53?i:-i),rgb(0x61c8dc));
  }
}
void stars(bool dim=false){
  clearFrame();uint16_t c=rgb(dim?0x1e5a66:0x45d1ee);
  for(int x=41;x<300;x+=34)for(int d=-11;d<=11;d++)for(int k=-1;k<=1;k++){
    pixel(x+d,53+k,c);
    if(abs(d)<=9){pixel(x+d,53+d+k,c);pixel(x+d,53-d+k,c);}
  }
  push();
}
const char noise[]="ABCDEF@HIJ_LM%OPQR^WX#YZab+defgh*xyz0123456789";
char glitch(){return noise[esp_random()%(sizeof(noise)-1)];}
void scramble(int tick){
  clearFrame();
  for(int j=0;j<4;j++)for(int i=0;i<25;i++)
    letter(28+11*i,23+20*j,glitch(),rgb((i+j*5+tick)%13<3?0xa2faff:0x32bcd9),true);
  push();
}
std::vector<Text> lines;
int page=0;
void layout(Text t){
  lines.clear();
  static const Text punctuation=u"。，、！？：；）】》”’.!?";
  while(!t.empty()){
    size_t end=std::min<size_t>(17,t.size());
    while(end>1&&end<t.size()&&punctuation.find(t[end])!=Text::npos)--end;
    lines.push_back(t.substr(0,end));t.erase(0,end);
  }
}
extern const uint8_t logo[] asm("_binary_logo_bin_start");
void instructionBackground(){
  memset(frame,0,sizeof frame);
  for(int y=0;y<90;y++)for(int x=0;x<90;x++){
    int off=2*(100*((y*100+50)/90)+(x*100+50)/90);
    int c=(logo[off]<<8)|logo[off+1];
    // A dim neutral watermark leaves the cyan glyphs legible.
    int gray=((c>>11)+((c>>5)&63)+(c&31))*2/5;
    frame[(VH-90)/2+y][(W-90)/2+x]=rgb(gray*0x010101);
  }
}
int draw(int locked){
  instructionBackground();int k=0,base=page*2;
  bool two=base+1<int(lines.size());
  for(int j=0;j<1+two;j++){
    auto &s=lines[base+j];
    for(int i=0;i<int(s.size());i++){
      bool done=k++<locked;
      letter(W/2+16*i-8*(int(s.size())-1),VH/2+(two?24*j-12:0),
             done?s[i]:glitch(),rgb(done?0x68d8ff:0x349ab2));
    }
  }
  push();return k;
}

Preferences prefs;
bool storage=false;
std::vector<String> items;
String last;
bool busy=false,more=false;
uint32_t began,finished;
int previous=-1;
void idle(){
  busy=more=false;last="";page=0;
  if(items.empty()){layout(u"暂无指令");draw(100);}
  else {
    clearFrame();
    for(int y=0;y<100;y++)
      memcpy(&frame[(VH-100)/2+y][(W-100)/2],logo+200*y,200);
    push();
  }
}
void receive(String message=""){
  if(busy){Serial.println("BUSY");return;}
  if(!message.length()){
    if(items.empty()){Serial.println("EMPTY");return;}
    do message=items[esp_random()%items.size()];while(items.size()>1&&message==last);
  }
  Text t=decode(message);
  if(t.empty()){Serial.println("INVALID");return;}
  last=message;layout(t);page=0;busy=true;more=false;previous=-1;began=millis();
  Serial.printf("START %u chars %u pages\n",unsigned(t.size()),unsigned((lines.size()+1)/2));
}
void update(){
  if(more&&millis()-finished>=4000){
    ++page;began=millis();previous=-1;busy=true;more=false;
  }
  if(!busy)return;
  int ms=millis()-began;
  if(!page&&ms<340){
    int k=ms/85;if(k!=previous){stars(!(k%2));previous=k;}return;
  }
  int t=ms-(page?0:340),tick=4+t/50;
  if(tick==previous)return;
  previous=tick;
  if(t<500){scramble(t/50);return;}
  int n=(t-500)/60;
  int count=draw(n);
  if(n<count)return;
  finished=millis();busy=false;more=(page+1)*2<lines.size();
  Serial.printf("DONE %d/%u chars=%d elapsed=%u\n",page+1,unsigned((lines.size()+1)/2),count,unsigned(finished-began));
}
void loadItems(){
  storage=prefs.begin("magicv3",false);
  if(storage&&prefs.isKey("library")){
    String s=prefs.getString("library","");
    int i=0;
    while(i<int(s.length())){
      int e=s.indexOf('\n',i);if(e<0)break;
      String sub=s.substring(i,e);if(decode(sub).size())items.push_back(sub);
      i=e+1;
    }
  }else items={"在下一盏路灯下停三秒","向窗外的第一朵云问好","把桌上的书向左移动一厘米","今天的第一杯水要用左手端起","写下此刻听见的三种声音","沿着影子的方向走七步"};
}
bool save(const std::vector<String>& next){
  String s="\n";
  for(const auto &v:next){s+=v;s+='\n';}
  if(!storage||s.length()>3400||!prefs.putString("library",s)){Serial.println("SAVE_FAILED");return false;}
  items=next;Serial.printf("SAVED %u\n",unsigned(items.size()));return true;
}
// Compare one physical row against the rendered image without changing pixels.
void checkRow(){
  int y=53;
  bus();window(VIEW_TOP+y,1);digitalWrite(CS,HIGH);SPI.endTransaction();
  SPI.beginTransaction(SPISettings(1000000,MSBFIRST,SPI_MODE0));start(0x2e);SPI.transfer(0);
  int same=0,rev=0,ink=0;
  for(int i=0;i<W;i++){
    int r=SPI.transfer(0)>>3,g=SPI.transfer(0)>>2,b=SPI.transfer(0)>>3;
    int c=__builtin_bswap16(frame[y][i]);ink+=c!=0;
    if(g==((c>>5)&63)){same+=(r==c>>11&&b==(c&31));rev+=(b==c>>11&&r==(c&31));}
  }
  digitalWrite(CS,HIGH);SPI.endTransaction();
  Serial.printf("CHECK %d/320 ink=%d\n",std::max(same,rev),ink);
}
void command(String s){
  s.trim();
  if(s=="LIST"){
    for(int i=0;i<int(items.size());++i)Serial.printf("%d %s\n",i+1,items[i].c_str());
    Serial.printf("END %u\n",unsigned(items.size()));return;
  }
  if(s=="NEXT"){receive();return;}
  if(s=="CHECK"){checkRow();return;}
  if(s=="IDLE"){idle();Serial.println("IDLE");return;}
  if(s.startsWith("TEST ")){receive(s.substring(5));return;}
  auto next=items;
  if(s.startsWith("ADD ")){
    String v=s.substring(4);v.trim();
    if(!decode(v).size()){Serial.println("INVALID");return;}
    if(std::find(items.begin(),items.end(),v)!=items.end()){Serial.println("DUPLICATE");return;}
    next.insert(next.begin(),v);if(save(next)&&items.size()==1)idle();
  }else if(s.startsWith("DEL ")){
    int i=s.substring(4).toInt();
    if(i<1||i>int(items.size())||s.substring(4)!=String(i)){Serial.println("BAD_INDEX");return;}
    bool reset=items[i-1]==last;next.erase(next.begin()+i-1);
    if(save(next)&&(reset||items.empty()))idle();
  }else Serial.println("UNKNOWN");
}
void setup(){
  Serial.setRxBufferSize(1024);Serial.begin(115200);
  pinMode(KEY,INPUT_PULLUP);panel();loadItems();idle();digitalWrite(BL,HIGH);
  Serial.printf("READY Magic v3 hz=%u items=%u storage=%d\n",hz,unsigned(items.size()),storage);
}
void loop(){
  static String rx;static bool overflow=false;
  while(Serial.available()){
    char c=Serial.read();
    if(c=='\n'){
      if(overflow)Serial.println("INVALID");else if(rx.length())command(rx);
      rx="";overflow=false;
    }else if(c!='\r'){if(rx.length()<350)rx+=c;else overflow=true;}
  }
  static bool raw=false,stable=false;
  static uint32_t changed=0;
  bool down=!digitalRead(KEY);
  if(down!=raw){raw=down;changed=millis();}
  if(stable!=raw&&millis()-changed>=25){
    stable=raw;if(stable)receive();
  }
  update();delay(1);
}


