package cn.irislea.asterrelay;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

/** v5.2 wire format. Only a complete LF-delimited reply may change the UI. */
final class Terminal {
    static final String[] VARIABLES={"方向","步数","颜色","页码","行数","秒数"};
    static String expand(String text) {
        ThreadLocalRandom r=ThreadLocalRandom.current();
        String[] values={new String[]{"左","右","前"}[r.nextInt(3)],""+r.nextInt(1,13),
            new String[]{"蓝色","绿色","红色","白色","黄色"}[r.nextInt(5)],
            ""+r.nextInt(1,101),""+r.nextInt(1,11),""+r.nextInt(3,31)};
        for(int i=0;i<values.length;i++)text=text.replace("{"+VARIABLES[i]+"}",values[i]);
        return text;
    }
    static String validate(String text){
        if(text.trim().isEmpty())return "请填写指令";
        if(text.length()>100)return "模板最多 100 字";
        for(char c:text.toCharArray())if(Character.isISOControl(c)||Character.isSurrogate(c))return "仅支持单行文字，不能含控制字符或表情";
        String v=expand(text);
        if(v.contains("{")||v.contains("}"))return "请检查变量名称和花括号";
        return null;
    }
    static String schedule(String min,String max){
        try{
            int a=Integer.parseInt(min.trim()),b=Integer.parseInt(max.trim());
            if(a>=10&&b>=a&&b<=86400)return "AUTO "+a+" "+b;
        }catch(NumberFormatException ignored){}
        return null;
    }
    static final class State {
        final String phase,text;
        final int min,max,left;
        final long done,skipped;
        State(String line){
            String[] p=line.split(" ",8);
            if(p.length<7||!p[0].equals("STATE")||!p[1].matches("IDLE|PENDING|READING|ACTIVE|TEST"))
                throw new IllegalArgumentException();
            phase=p[1];min=Integer.parseInt(p[2]);max=Integer.parseInt(p[3]);left=Integer.parseInt(p[4]);
            done=Long.parseLong(p[5]);skipped=Long.parseLong(p[6]);
            text=p.length==8&&phase.equals("ACTIVE")?p[7]:"";
        }
        String rate(){return done+skipped==0?"—":String.format(Locale.ROOT,"%.1f%%",100.0*done/(done+skipped));}
        boolean sameTask(State other){
            return other!=null&&phase.equals(other.phase)&&text.equals(other.text)&&done==other.done&&skipped==other.skipped;
        }
    }
    static int verifiedOldIndex(List<String> before,List<String> after,String added,String old){
        if(after.size()!=before.size()+1||!after.get(0).equals(added)||!before.equals(after.subList(1,after.size())))return -1;
        int index=before.indexOf(old);
        return index<0?-1:index+2;
    }
    static String error(String s){
        switch(s){
            case "NOT_READY":case "BUSY":return "终端正在处理指令，请等待解码结束";
            case "OCCUPIED":return "请先处理当前指令";
            case "EMPTY":return "指令库为空";
            case "INVALID":return "终端拒绝了内容，请检查长度、变量或字库";
            case "DUPLICATE":return "指令库中已有相同内容";
            case "BAD_INDEX":return "指令序号已变化，请重新同步";
            case "SAVE_FAILED":return "终端存储不足或写入失败，原条目仍保留";
            case "UNKNOWN":return "终端不支持该命令";
            default:return null;
        }
    }
    static final class Request {
        final String op;
        final byte[] data;
        final List<String> rows=new ArrayList<>();
        final ByteArrayOutputStream buffer=new ByteArrayOutputStream();
        int offset;
        boolean writing,complete;
        String error;
        Request(String cmd){
            if(cmd.contains("\n")||cmd.contains("\r")||cmd.indexOf(0)>=0)throw new IllegalArgumentException();
            op=cmd.split(" ",2)[0];
            data=(cmd+"\n").getBytes(StandardCharsets.UTF_8);
            if(data.length>351)throw new IllegalArgumentException();
        }
        byte[] next(){
            if(writing||offset==data.length)return null;
            int from=offset;offset=Math.min(data.length,from+20);
            writing=true;return Arrays.copyOfRange(data,from,offset);
        }
        boolean finished(){return complete&&!writing&&offset==data.length;}
        void feed(byte[] bytes){
            for(byte b:bytes){
                if(complete)throw new IllegalArgumentException();
                if(b==10){
                    String line=new String(buffer.toByteArray(),StandardCharsets.UTF_8);
                    buffer.reset();
                    if(line.endsWith("\r"))line=line.substring(0,line.length()-1);
                    if(line.indexOf('\ufffd')>=0)throw new IllegalArgumentException();
                    accept(line);
                }else if(buffer.size()<512)buffer.write(b);
                else throw new IllegalArgumentException();
            }
        }
        void accept(String line){
            error=Terminal.error(line);
            if(error!=null){complete=true;return;}
            if(op.equals("LIST")){
                if(line.equals("END "+rows.size())){complete=true;return;}
                String n=(rows.size()+1)+" ";
                if(!line.startsWith(n)||rows.size()>=1700)throw new IllegalArgumentException();
                rows.add(line.substring(n.length()));return;
            }
            if(op.equals("HISTORY")){
                if(line.equals("END HISTORY")){complete=true;return;}
                if(!line.matches("[+-].+")||rows.size()>=6)throw new IllegalArgumentException();
                rows.add(line);return;
            }
            String expected;
            switch(op){
                case "STATE":new State(line);expected="STATE ";break;
                case "ADD":case "DEL":expected="SAVED ";break;
                case "NEXT":case "REPLAY":expected="START ";break;
                case "PUSH":expected="PENDING";break;
                case "SKIP":expected="SKIPPED";break;
                case "FULFILL":expected="FULFILLED";break;
                case "AUTO":expected="CONFIGURED";break;
                default:throw new IllegalArgumentException();
            }
            if(!line.startsWith(expected))throw new IllegalArgumentException();
            rows.add(line);complete=true;
        }
    }
}
