package cn.irislea.asterrelay;

import java.util.UUID;
import java.nio.charset.StandardCharsets;
import java.io.ByteArrayOutputStream;

final class Protocol {
    static final UUID SERVICE=id(1), RX=id(2), TX=id(3);
    static final UUID CCCD=UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");
    static UUID id(int n){return UUID.fromString("6e40000"+n+"-b5a3-f393-e0a9-e50e24dcca9e");}
    static byte[] ping(){return "PING\n".getBytes(StandardCharsets.US_ASCII);}
    private final ByteArrayOutputStream pending=new ByteArrayOutputStream();
    void reset(){pending.reset();}
    boolean feed(byte[] part){
        boolean pong=false;
        for(byte b:part){
            if(b==10){
                String line=new String(pending.toByteArray(),StandardCharsets.US_ASCII);
                pong |= line.equals("PONG") || line.equals("PONG\r");
                reset();
            }else if(pending.size()<64)pending.write(b);
        }
        return pong;
    }
}
