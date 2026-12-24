package cn.irislea.asterrelay;
import java.util.Arrays;
import java.nio.charset.StandardCharsets;
public class ProtocolTest {
  static Terminal.Request request(String command,String reply,int size) {
    Terminal.Request r=new Terminal.Request(command);
    java.io.ByteArrayOutputStream sent=new java.io.ByteArrayOutputStream();
    while(r.offset<r.data.length){
      byte[] bytes=r.next();
      assert bytes.length<=20 && r.next()==null;
      sent.write(bytes,0,bytes.length);
      if(r.offset<r.data.length)r.writing=false;
    }
    assert Arrays.equals(sent.toByteArray(),(command+"\n").getBytes(StandardCharsets.UTF_8));
    byte[] input=reply.getBytes(StandardCharsets.UTF_8);
    for(int i=0;i<input.length;i+=size)r.feed(Arrays.copyOfRange(input,i,Math.min(i+size,input.length)));
    assert !r.finished();
    r.writing=false;assert r.finished();
    return r;
  }
  static void manager(){
    String chars=String.join("",java.util.Collections.nCopies(100,"星"));
    for(int k=1;k<=20;k++){
      assert request("ADD "+chars,"SAVED 2\n",k).offset==305;
      assert request("LIST","1 "+chars+"\n2 写一封信\nEND 2\n",k).rows.equals(Arrays.asList(chars,"写一封信"));
      assert request("HISTORY","+"+chars+"\n-第二条\nEND HISTORY\n",k).rows.get(1).equals("-第二条");
      Terminal.State active=new Terminal.State(request("STATE","STATE ACTIVE 10 20 0 16 2 向 左走\n",k).rows.get(0));
      assert active.text.equals("向 左走") && active.rate().equals("88.9%");
    }
    assert new Terminal.State("STATE PENDING 0 0 0 0 0 隐藏").text.isEmpty();
    assert new Terminal.State("STATE READING 0 0 0 0 0 未解码").text.isEmpty();
    assert new Terminal.State("STATE IDLE 0 0 0 0 0 ").rate().equals("—");
    assert request("LIST","END 0\n",2).rows.isEmpty();
    assert request("HISTORY","END HISTORY\n",3).rows.isEmpty();
    assert request("DEL 2","SAVED 1\n",20).error==null;
    assert request("PUSH","PENDING\n",20).error==null;
    assert request("AUTO 10 10","CONFIGURED\n",3).error==null;
    assert request("NEXT","START 7 chars 1 pages\n",3).error==null;
    assert request("FULFILL","FULFILLED\n",1).error==null;
    assert request("SKIP","SKIPPED\n",2).error==null;
    assert request("PUSH "+chars,"OCCUPIED\n",2).error!=null;
    assert request("ADD "+chars,"SAVE_FAILED\n",2).error!=null;
    assert Terminal.verifiedOldIndex(Arrays.asList("甲","乙"),Arrays.asList("新","甲","乙"),"新","乙")==3;
    assert Terminal.verifiedOldIndex(Arrays.asList("甲","乙"),Arrays.asList("新","乙","甲"),"新","乙")==-1;
    assert Terminal.verifiedOldIndex(Arrays.asList("甲"),Arrays.asList("甲"),"新","甲")==-1;
    boolean blocked=false;
    try{request("LIST","1 案例\nEND 2\n",3);}catch(IllegalArgumentException e){blocked=true;}
    assert blocked;
    blocked=false;
    try{new Terminal.Request("ADD one\nDEL 1");}catch(IllegalArgumentException e){blocked=true;}
    assert blocked;
    assert Terminal.validate(chars)==null && Terminal.validate(chars+"星")!=null;
    assert Terminal.validate("移向{未知}")!=null && Terminal.validate("a\nb")!=null;
    for(int i=0;i<100;i++){
      String[] a=Terminal.expand("{方向}/{方向}/{步数}/{颜色}/{页码}/{行数}/{秒数}").split("/");
      assert a[0].equals(a[1])&&!Arrays.toString(a).contains("{");
    }
    assert Terminal.schedule("10","86400").equals("AUTO 10 86400");
    assert Terminal.schedule("9","10")==null && Terminal.schedule("11","10")==null;
    System.out.println("Manager protocol PASS");
  }

  public static void main(String[] args){
    manager();
    Protocol p=new Protocol();
    assert Arrays.equals(Protocol.ping(),new byte[]{80,73,78,71,10});
    for(int i=0;i<5;i++){
      byte[] b="PONG\n".getBytes(StandardCharsets.US_ASCII);
      assert !p.feed(Arrays.copyOf(b,i));
      assert p.feed(Arrays.copyOfRange(b,i,5));
    }
    assert !p.feed("PONG!\n".getBytes());
    assert !p.feed("PO".getBytes());p.reset();
    assert !p.feed("NG\n".getBytes());
    assert p.feed("UNKNOWN\nPONG\r\n".getBytes());
    Reconnect r=new Reconnect();
    assert !r.allowed() && !r.matches("A") && r.nextDelay()==-1;
    r.success("AB:01");
    assert r.matches("ab:01") && !r.matches("AB:02");
    assert r.nextDelay()==3 && r.pending;
    assert r.nextDelay()==6 && r.nextDelay()==12 && r.nextDelay()==-1 && !r.pending;
    r.resume();assert r.nextDelay()==3;
    r.pause();assert !r.allowed() && !r.pending && r.nextDelay()==-1;
    r.resume();assert r.matches("AB:01");
    r.success("AB:02");assert !r.matches("AB:01");
    System.out.println("Protocol and reconnect PASS");
  }
}
