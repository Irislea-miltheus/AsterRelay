#pragma once
#include <BLEDevice.h>
#include <BLEServer.h>
#include <BLE2902.h>
#include <BLESecurity.h>
#include <atomic>

// NUS framing: UTF-8 commands terminated by LF. No business logic in BT callbacks.
void command(String s);
namespace radio {
constexpr char SERVICE[]="6e400001-b5a3-f393-e0a9-e50e24dcca9e";
constexpr char RX[]="6e400002-b5a3-f393-e0a9-e50e24dcca9e";
constexpr char TX[]="6e400003-b5a3-f393-e0a9-e50e24dcca9e";
BLEServer *server=nullptr;
BLECharacteristic *tx=nullptr;
BLE2902 *subscription=nullptr;
QueueHandle_t queue=nullptr;
struct Packet { uint16_t len; uint8_t data[350]; };
std::atomic<int> peer{-1};
std::atomic<bool> closing{false}, overflow{false};
bool enabled=false, online=false, dropping=false;
uint32_t expires=0, received=0, sent=0;
std::atomic<int> passkey{-1}, authResult{0};
std::atomic<bool> connected{false}, denyPair{false};
bool fast=false, advertising=false, pinVisible=false, resetting=false;
uint32_t switchAt=0, restartAt=0, resetDeadline=0;
int bonds(){return server?esp_ble_get_bond_device_num():0;}
bool occupied(){return peer>=0||pinVisible||resetting;}

String line;
size_t cursor=0;
struct Response : Print {
  String data;
  bool capture=false;
  size_t write(uint8_t b) override {
    if(!capture)return Serial.write(b);
    if(b!='\r')data+=char(b);
    return 1;
  }
} reply;
// Report only state transitions, never keys, addresses or message contents.
struct Pairing:BLESecurityCallbacks {
  uint32_t onPassKeyRequest() override {return 0;}
  void onPassKeyNotify(uint32_t key) override {
    // A fresh pairing must never silently replace the saved owner.
    if(denyPair){authResult=-1;return;}
    else passkey=int(key);
    Serial.println("TRACE PASSKEY");
  }
  bool onSecurityRequest() override {return peer>=0;}
  bool onConfirmPIN(uint32_t) override {return false;}
  void onAuthenticationComplete(esp_ble_auth_cmpl_t a) override {
    if(peer>=0){
      if(!a.success)authResult=-1;
      else {denyPair=true;authResult=1;}
    }
    Serial.printf("TRACE AUTH_%s reason=0x%02x\n",a.success?"OK":"FAIL",unsigned(a.fail_reason));
  }
};
struct Connections:BLEServerCallbacks {
  void onConnect(BLEServer *s,esp_ble_gatts_cb_param_t *p) override {
    int expected=-1;
    if(closing||!peer.compare_exchange_strong(expected,p->connect.conn_id))
      s->disconnect(p->connect.conn_id);
    else connected=true;
  }
  void onDisconnect(BLEServer*,esp_ble_gatts_cb_param_t *p) override {
    int expected=p->disconnect.conn_id;
    if(peer.compare_exchange_strong(expected,-1)){
      closing=true;
      Serial.printf("TRACE DISCONNECTED reason=0x%x\n",unsigned(p->disconnect.reason));
    }
  }
};
struct Receiver:BLECharacteristicCallbacks {
  void onWrite(BLECharacteristic *c) override {
    auto v=c->getValue();
    Packet packet;
    if(v.empty())return;
    if(v.size()>sizeof packet.data){overflow=true;return;}
    packet.len=v.size();memcpy(packet.data,v.data(),packet.len);
    if(xQueueSend(queue,&packet,0)!=pdTRUE)overflow=true;
  }
};
bool init(){
  if(server)return true;
  queue=xQueueCreate(10,sizeof(Packet));
  if(!queue)return false;
  BLEDevice::init("AsterRelay");
  static Pairing pairing;
  BLEDevice::setSecurityCallbacks(&pairing);
  static BLESecurity security;
  security.setCapability(ESP_IO_CAP_OUT);
  security.setKeySize(16);
  security.setAuthenticationMode(ESP_LE_AUTH_REQ_SC_MITM_BOND);
  security.setInitEncryptionKey(ESP_BLE_ENC_KEY_MASK|ESP_BLE_ID_KEY_MASK);
  security.setRespEncryptionKey(ESP_BLE_ENC_KEY_MASK|ESP_BLE_ID_KEY_MASK);
  server=BLEDevice::createServer();
  static Connections connections;
  static Receiver receiver;
  server->setCallbacks(&connections);
  auto service=server->createService(SERVICE);
  tx=service->createCharacteristic(TX,BLECharacteristic::PROPERTY_NOTIFY);
  tx->setAccessPermissions(ESP_GATT_PERM_READ_ENC_MITM);
  subscription=new BLE2902();
  tx->addDescriptor(subscription);
  auto rx=service->createCharacteristic(RX,BLECharacteristic::PROPERTY_WRITE);
  rx->setAccessPermissions(ESP_GATT_PERM_WRITE_ENC_MITM);
  rx->setCallbacks(&receiver);
  service->start();
  auto adv=BLEDevice::getAdvertising();
  adv->addServiceUUID(SERVICE);
  adv->setScanResponse(true);
  return true;
}
void status(){
  const char* state=!enabled?"OFF":online?"ONLINE":peer>=0?"CONNECTED":"OPEN";
  Serial.printf("BLE %s bonds=%d adv=%s heap=%u\n",state,bonds(),
    !advertising?"idle":fast?"fast":"slow",ESP.getFreeHeap());
}
void advertise(bool quick){
  if(!enabled||peer>=0||closing)return;
  auto a=BLEDevice::getAdvertising();
  if(advertising){a->stop();delay(25);}
  if(peer>=0||closing)return;
  // Units of 0.625 ms. Never include a pairing code in the advertisement.
  fast=quick;
  a->setMinInterval(quick?96:1280);
  a->setMaxInterval(quick?144:1600);
  denyPair=bonds()!=0;
  a->start();advertising=true;switchAt=millis()+30000;
}
void openWindow(){
  if(!init()){Serial.println("BLE NO_MEMORY");return;}
  if(!enabled&&prefs.getBool("bleOff",false)&&!prefs.putBool("bleOff",false)){
    Serial.println("BLE SAVE_FAILED");return;
  }
  enabled=true;
  if(peer<0&&!closing)advertise(true);
  status();
}
void boot(){
  if(!prefs.getBool("bleOff",false))openWindow();
}
void hidePin(){
  if(!pinVisible)return;
  pinVisible=false;
  if(busy||more)previous=-1;
  else restoreDisplay();
}
void clearLink(){
  hidePin();
  passkey=-1;authResult=0;connected=false;
  online=false;line="";reply.data="";cursor=0;dropping=false;
  overflow=false;subscription->setNotifications(false);xQueueReset(queue);
}
void endLink(){
  int id=peer.load();
  if(id>=0&&!closing){closing=true;server->disconnect(id);}
}
void disable(){
  if(!prefs.putBool("bleOff",true)){Serial.println("BLE SAVE_FAILED");return;}
  enabled=false;
  if(advertising)BLEDevice::getAdvertising()->stop();
  advertising=false;endLink();hidePin();status();
}
void forget(){
  if(!init())return;
  if(advertising)BLEDevice::getAdvertising()->stop();
  advertising=false;endLink();hidePin();
  resetting=true;resetDeadline=millis()+5000;
  int count=bonds();
  if(count>0){
    std::vector<esp_ble_bond_dev_t> list(count);
    if(esp_ble_get_bond_device_list(&count,list.data())==ESP_OK)
      for(int i=0;i<count;i++)esp_ble_remove_bond_device(list[i].bd_addr);
  }
  Serial.println("BLE CLEARING");
}
void execute(){
  line.trim();
  if(!line.length())return;
  if(!online){online=true;hidePin();Serial.println("BLE ONLINE");}
  expires=0;
  reply.capture=true;
  if(line=="PING"){Serial.println("TRACE PING");reply.println("PONG");}
  else if(line=="LIST"||line=="STATE"||line=="HISTORY"||line=="PUSH"||
          line=="NEXT"||line=="REPLAY"||line=="FULFILL"||line=="SKIP"||
          line.startsWith("ADD ")||line.startsWith("DEL ")||
          line.startsWith("PUSH ")||line.startsWith("AUTO "))command(line);
  else reply.println("UNKNOWN");
  reply.capture=false;
  line="";
}
void tick(){
  if(!server)return;
  uint32_t now=millis();
  if(closing){
    if(peer>=0)return;
    clearLink();advertising=false;restartAt=now+350;closing=false;
  }
  if(resetting){
    if(bonds()==0||int32_t(now-resetDeadline)>=0){
      resetting=false;
      Serial.println(bonds()==0?"BLE CLEARED":"BLE CLEAR_FAILED");
      restartAt=now+500;
    }
    return;
  }
  if(!enabled){if(peer>=0)endLink();return;}
  if(connected.exchange(false)){
    advertising=false;expires=now+120000;
    Serial.println("TRACE LINK");
  }
  if(peer<0){
    if(!advertising&&int32_t(now-restartAt)>=0)advertise(true);
    else if(advertising&&fast&&int32_t(now-switchAt)>=0)advertise(false);
    return;
  }
  int auth=authResult.exchange(0);
  int code=passkey.exchange(-1);
  if(auth<0||overflow||(expires&&int32_t(now-expires)>=0)){
    Serial.println(auth<0?"TRACE REJECT":"TRACE TIMEOUT_OR_OVERFLOW");
    endLink();return;
  }
  if(auth>0)hidePin();
  else if(code>=0){
    char buf[16];snprintf(buf,sizeof buf,"BLE %06d",code);
    Text label;for(char *p=buf;*p;p++)label+=char16_t(*p);
    pinVisible=true;showLabel(label.c_str());
  }
  static bool subscribed=false;

  bool notify=subscription->getNotifications();
  if(subscribed!=notify){
    subscribed=notify;
    Serial.println(notify?"TRACE TX_ON":"TRACE TX_OFF");
  }
  if((line.length()||dropping)&&now-received>5000){
    Serial.println("TRACE PARTIAL_TIMEOUT");endLink();return;
  }
  if(reply.data.length()){
    if(now-sent<30)return;
    auto part=reply.data.substring(cursor,cursor+20);
    tx->setValue((uint8_t*)part.c_str(),part.length());tx->notify();
    sent=now;cursor+=part.length();
    if(cursor>=reply.data.length()){cursor=0;reply.data="";}
    return;
  }
  Packet packet;
  if(!xQueueReceive(queue,&packet,0))return;
  if(!subscription->getNotifications()){
    // A paired client may retry its first write before restoring the CCCD.
    // Discard up to the terminator so a partial command cannot be executed.
    Serial.println("TRACE NEED_TX");
    line="";received=now;dropping=packet.data[packet.len-1]!='\n';

    return;
  }
  received=now;
  for(unsigned i=0;i<packet.len;i++){
    char c=packet.data[i];
    if(c=='\n'){
      if(i+1!=packet.len||dropping){line="";dropping=false;reply.data="INVALID\n";}
      else execute();
      break;
    }
    if(c=='\r')continue;
    if(!c||line.length()>=350)dropping=true;
    else if(!dropping)line+=c;
  }
}
}
