package cn.irislea.asterrelay;

import android.Manifest;
import android.app.Activity;
import android.bluetooth.*;
import android.bluetooth.le.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.text.SimpleDateFormat;

@SuppressWarnings("deprecation")
public class MainActivity extends Activity {
    private static final int BG=0xff10171e, CARD=0xff18232d, INK=0xff080f15,
        GOLD=0xffefce95, CYAN=0xff81ebf4, WHITE=0xfff4f2eb, DIM=0xffb1bec9, RED=0xffffad96;
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final Protocol protocol=new Protocol();
    private final List<String> events=new ArrayList<>();
    private final Map<String,BluetoothDevice> devices=new LinkedHashMap<>();
    private final Set<String> names=new HashSet<>(),services=new HashSet<>();
    private BluetoothAdapter adapter;
    private BluetoothLeScanner scanner;
    private ScanCallback scanning;
    private BluetoothGatt link;
    private BluetoothGattCharacteristic rx;
    private TextView status,help,log,stages,display;
    private LinearLayout choices;
    private Button connect,test,forget;
    private TextView known;
    private final Reconnect auto=new Reconnect();
    private boolean foreground,looking;
    private final Runnable retry=()->{
        if(foreground&&link==null&&scanning==null&&auto.allowed()&&permitted())scan();
    };
    private void retryLater(){
        ui.removeCallbacks(retry);
        if(!foreground||!auto.allowed()||!permitted()||isFinishing()||isDestroyed())return;
        int seconds=auto.nextDelay();
        if(seconds<0){
            record("已暂停自动重连");
            help.setText("请确认终端已开机，点击扫描重试。升级后若反复出现错误 5，请在系统蓝牙中移除旧版绑定。");
            return;
        }
        record(seconds+" 秒后重连");
        help.append("  "+seconds+" 秒后自动重连。");
        connect.setText("暂停自动重连");
        ui.postDelayed(retry,seconds*1000L);
    }
    private void showKnown(){
        boolean saved=!auto.address.isEmpty();
        known.setText(saved?"已记住  AsterRelay  ·  "+auto.address.substring(12):"首次通信通过后，将记住这台终端");
        forget.setVisibility(saved?View.VISIBLE:View.GONE);
    }
    private void remember(){
        String address=link.getDevice().getAddress();
        auto.success(address);
        getPreferences(MODE_PRIVATE).edit().putString("last",address).apply();
        showKnown();
    }
    private void manualStop(){
        ui.removeCallbacks(retry);auto.pause();looking=false;
        choices.removeAllViews();
    }
    private void forgetLocal(){
        manualStop();
        close("已取消记忆","不会主动连接这台终端。系统配对和终端绑定仍然保留。");
        auto.address="";
        getPreferences(MODE_PRIVATE).edit().remove("last").apply();
        showKnown();
    }
    private boolean ready,waiting,writing,bonding,retried;
    private int timer;
    private long start;
    private String step="待连接";
    // Single flight: wait for both the Android write callback and the terminal reply.
    interface Result {void accept(List<String> rows);}
    private Terminal.Request request;
    private Result result;
    private boolean online,loading,editing;
    private Runnable queued;
    private Terminal.State state;
    private List<String> library=new ArrayList<>(),historyRows=new ArrayList<>();
    private final Runnable poll=()->{if(foreground&&online&&request==null&&!waiting&&!writing)refresh(false);};
    private void schedulePoll(){
        ui.removeCallbacks(poll);
        if(online&&foreground)ui.postDelayed(poll,state!=null&&state.phase.equals("READING")?650:1600);
    }
    private void resetManager(){
        ui.removeCallbacks(poll);
        if(editing)toast("编辑未完成，请重连核对新旧条目");
        editing=false;online=loading=false;request=null;result=null;queued=null;state=null;
        library=new ArrayList<>();historyRows=new ArrayList<>();
        if(editor!=null)editor.dismiss();
        if(confirm!=null)confirm.dismiss();
        if(pages!=null){
            if(tab!=4)switchPage(4);
            clearForm();render();
        }
    }
    private void beginSync(){
        if(link==null||writing||waiting||online||!step.equals("已通过"))return;
        ++timer;online=true;loading=true;test.setEnabled(false);
        refresh(true);
    }
    private void afterSync(Runnable action){
        if(!online||loading||waiting||writing||editing){toast("请等待终端同步完成");return;}
        if(request!=null){
            if(request.op.equals("STATE")&&queued==null){queued=action;return;}
            toast("正在处理上一项操作");return;
        }
        action.run();
    }
    private void send(String cmd,Result handler){
        if(!online||link==null||request!=null)return;
        ui.removeCallbacks(poll);
        request=new Terminal.Request(cmd);result=handler;
        if(!request.op.equals("STATE"))record("发送 "+request.op);
        test.setEnabled(false);
        deadline(request.op.equals("LIST")?40:15,()->close("响应超时","未自动重发，请重连核对终端。"));
        advance();
    }
    private void advance(){
        if(request==null)return;
        if(request.finished()){
            Terminal.Request done=request;Result callback=result;
            request=null;result=null;++timer;
            if(done.error!=null){
                record(done.error);
                toast(editing&&done.op.equals("DEL")?"新条目已添加，旧条目未删除，请核对":done.error);
                editing=false;loading=false;queued=null;
                refresh(true);return;
            }
            callback.accept(done.rows);
            if(request!=null)return;
            if(queued!=null){
                Runnable run=queued;queued=null;run.run();
                if(request!=null)return;
            }
            test.setEnabled(true);schedulePoll();return;
        }
        byte[] chunk=request.next();
        if(chunk==null)return;
        try{
            boolean ok;
            if(Build.VERSION.SDK_INT>=33)ok=link.writeCharacteristic(rx,chunk,BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT)==BluetoothStatusCodes.SUCCESS;
            else{rx.setWriteType(BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT);rx.setValue(chunk);ok=link.writeCharacteristic(rx);}
            if(!ok)close("发送失败","请重连后核对终端，未重发操作。");
        }catch(RuntimeException e){failure(e);}
    }
    private void refresh(boolean full){
        if(full){loading=true;badge.setText("◌  正在同步");}
        send("STATE",rows->{
            Terminal.State prev=state;state=new Terminal.State(rows.get(0));
            boolean changed=prev==null||prev.done!=state.done||prev.skipped!=state.skipped;
            renderState();
            if(full){
                send("LIST",list->{
                    library=list;
                    send("HISTORY",logRows->{
                        historyRows=logRows;loading=false;render();
                        if(firstSync){firstSync=false;switchPage(0);}
                    });
                });
            }else if(changed)send("HISTORY",logRows->{historyRows=logRows;renderHistory();});
        });
    }
    private void act(String cmd,String done){
        Terminal.State before=state;
        afterSync(()->{
            if(cmd.startsWith("AUTO ")){
                send(cmd,r->{dirty=false;toast(done);refresh(false);});return;
            }
            send("STATE",r->{
                state=new Terminal.State(r.get(0));renderState();
                if(!state.sameTask(before)){
                    toast("终端状态已变化，请核对后重试");refresh(true);return;
                }
                send(cmd,x->{dismissEditor();toast(done);switchPage(0);refresh(false);});
            });
        });
    }
    private void saveEntry(String old,String value){
        afterSync(()->{
            if(value!=null&&library.contains(value)){toast("指令已存在");return;}
            if(old==null){
                send("ADD "+value,r->{dismissEditor();toast("已添加到终端");refresh(true);});return;
            }
            List<String> snapshot=new ArrayList<>(library);
            send("LIST",before->{
                if(!snapshot.equals(before)||!before.contains(old)){
                    toast("指令库已变化，请重新选择");dismissEditor();refresh(true);return;
                }
                if(value==null){
                    send("DEL "+(before.indexOf(old)+1),r->{toast("已删除");refresh(true);});return;
                }
                editing=true;
                send("ADD "+value,r->send("LIST",after->{
                    int index=Terminal.verifiedOldIndex(before,after,value,old);
                    if(index<1){
                        editing=false;toast("未删除旧条目，请核对指令库");dismissEditor();refresh(true);return;
                    }
                    send("DEL "+index,ack->{editing=false;dismissEditor();toast("已保存修改");refresh(true);});
                }));
            });
        });
    }

    private LinearLayout[] pages;
    private final String[] titles={"终端","指令库","下发","记录","设备"};
    private final Button[] nav=new Button[5];
    private ScrollView scroll;
    private int tab=4,limit=20;
    private boolean dirty,firstSync=true;
    private TextView badge,phase,body,summary,stats,libraryCount,scheduleInfo,rate,totals;
    private Button next,fulfill,skip,randomPush;
    private LinearLayout entries,records,actions;
    private EditText search,min,max;
    private android.app.AlertDialog editor,confirm;
    private void toast(String msg){Toast.makeText(this,msg,Toast.LENGTH_SHORT).show();}
    private LinearLayout row(LinearLayout parent,int margin){
        LinearLayout r=new LinearLayout(this);r.setOrientation(LinearLayout.HORIZONTAL);add(parent,r,margin);return r;
    }
    private Button small(LinearLayout r,String name,boolean primary,Runnable action){
        Button b=button(r,name,primary,0);b.setMinWidth(0);b.setMinimumWidth(0);b.setMinHeight(dp(44));
        b.setMinimumHeight(dp(44));b.setTextSize(14);b.setPadding(dp(3),dp(7),dp(3),dp(7));
        LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(0,-2,1);
        if(r.getChildCount()>1)params.leftMargin=dp(6);
        b.setLayoutParams(params);b.setOnClickListener(v->action.run());return b;
    }
    private EditText field(LinearLayout p,String hint,boolean number){
        EditText t=new EditText(this);t.setHint(hint);t.setTextSize(16);t.setTextColor(WHITE);
        t.setHintTextColor(DIM);t.setPadding(dp(12),dp(12),dp(12),dp(12));
        t.setBackground(box(INK,0xff41505a,10));t.setSingleLine(true);
        if(number)t.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        add(p,t,10);return t;
    }
    private void watch(EditText input,Runnable action){
        input.addTextChangedListener(new android.text.TextWatcher(){
            public void beforeTextChanged(CharSequence s,int a,int b,int c){}
            public void onTextChanged(CharSequence s,int a,int b,int c){}
            public void afterTextChanged(android.text.Editable e){action.run();}
        });
    }
    private void switchPage(int i){
        if(i!=4&&(!online||state==null||loading)){toast("请先连接终端");return;}
        tab=i;
        for(int k=0;k<pages.length;k++){
            pages[k].setVisibility(k==tab?View.VISIBLE:View.GONE);
            nav[k].setTextColor(k==tab?INK:DIM);
            nav[k].setBackground(box(k==tab?GOLD:BG,0,10));nav[k].setSelected(k==tab);
        }
        View f=getCurrentFocus();
        if(f!=null){
            getSystemService(android.view.inputmethod.InputMethodManager.class).hideSoftInputFromWindow(f.getWindowToken(),0);
            f.clearFocus();
        }
        scroll.scrollTo(0,0);
        if(tab==1)renderLibrary();
        if(tab==3)renderHistory();
    }
    private void buildPages(LinearLayout shell){
        LinearLayout top=row(shell,0);top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(18),dp(13),dp(18),dp(8));
        TextView brand=label(top,"◇  A S T E R   R E L A Y",14,GOLD,0);
        brand.setTypeface(Typeface.SERIF,Typeface.BOLD);
        brand.setLayoutParams(new LinearLayout.LayoutParams(0,-2,1));
        badge=label(top,"○  未连接",12,DIM,0);
        badge.setLayoutParams(new LinearLayout.LayoutParams(-2,-2));badge.setOnClickListener(v->switchPage(4));
        shell.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout stack=new LinearLayout(this);stack.setOrientation(LinearLayout.VERTICAL);
        stack.setPadding(dp(18),dp(6),dp(18),dp(26));scroll.addView(stack);
        LinearLayout bars=row(shell,0);bars.setPadding(dp(9),dp(9),dp(9),dp(9));
        pages=new LinearLayout[5];
        for(int k=0;k<5;k++){
            int i=k;pages[k]=new LinearLayout(this);pages[k].setOrientation(LinearLayout.VERTICAL);
            add(stack,pages[k],0);nav[k]=small(bars,titles[k],false,()->switchPage(i));
        }
        LinearLayout home=pages[0];
        heading(home,"指令终端","01   /   RECEIVER");
        LinearLayout glass=card(home,INK);glass.setBackground(box(INK,0xff776345,16));
        phase=label(glass,"",14,GOLD,0);
        body=label(glass,"",22,CYAN,12);body.setMinHeight(dp(124));body.setGravity(Gravity.CENTER);
        body.setLineSpacing(dp(6),1);body.setShadowLayer(7,0,0,0x8078e6f9);
        summary=label(glass,"",13,DIM,12);
        next=button(home,"接收指令",true,14);
        next.setOnClickListener(v->{
            boolean replay=state!=null&&state.phase.equals("ACTIVE");
            act(replay?"REPLAY":"NEXT",replay?"终端正在重播":"终端正在解码");
        });
        actions=row(home,10);
        fulfill=small(actions,"已履行",true,()->act("FULFILL","已记为履行"));
        skip=small(actions,"跳过",false,()->confirm("跳过这条指令？",state.text,()->act("SKIP","已跳过")));
        stats=label(home,"",15,GOLD,20);stats.setOnClickListener(v->switchPage(3));
        LinearLayout quick=row(home,14);
        small(quick,"同步终端",false,()->afterSync(()->refresh(true)));
        small(quick,"编写指令",false,()->edit(null,true));

        LinearLayout lib=pages[1];heading(lib,"指令库","02   /   ARCHIVE");
        libraryCount=label(lib,"",14,DIM,8);
        search=field(lib,"搜索模板或变量",false);
        watch(search,()->{limit=20;if(tab==1)renderLibrary();});
        button(lib,"＋  新增指令",true,10).setOnClickListener(v->edit(null,false));
        entries=new LinearLayout(this);entries.setOrientation(LinearLayout.VERTICAL);add(lib,entries,0);

        LinearLayout out=pages[2];heading(out,"主动下发","03   /   DISPATCH");
        randomPush=button(out,"立即随机下发",true,16);
        randomPush.setOnClickListener(v->act("PUSH","已下发，等待接收"));
        button(out,"编写单次指令",false,9).setOnClickListener(v->edit(null,true));
        LinearLayout clock=card(out,CARD);
        label(clock,"自动下发",18,WHITE,0);scheduleInfo=label(clock,"",14,CYAN,7);
        label(clock,"最短间隔（秒）",13,DIM,15);min=field(clock,"例如 600",true);
        label(clock,"最长间隔（秒）",13,DIM,12);max=field(clock,"例如 1800",true);
        watch(min,()->dirty=true);watch(max,()->dirty=true);
        label(clock,"10–86400 秒。相同数值表示固定间隔。终端独立计时，处理完当前指令后继续下发。",13,DIM,12);
        button(clock,"保存并启用",true,15).setOnClickListener(v->{
            String cmd=Terminal.schedule(min.getText().toString(),max.getText().toString());
            if(cmd==null){toast("请输入 10–86400 的整数，最短不能大于最长");return;}
            act(cmd,"自动下发已开启");
        });
        button(clock,"关闭自动下发",false,8).setOnClickListener(v->act("AUTO 0 0","自动下发已关闭"));

        LinearLayout rec=pages[3];heading(rec,"履行记录","04   /   JOURNAL");
        LinearLayout meter=card(rec,INK);label(meter,"累计履行率",14,GOLD,0);
        rate=label(meter,"—",34,CYAN,3);totals=label(meter,"",15,WHITE,4);
        label(rec,"最近 6 条  ·  最新在前",14,DIM,18);
        records=new LinearLayout(this);records.setOrientation(LinearLayout.VERTICAL);add(rec,records,0);
        switchPage(4);
    }
    private void heading(LinearLayout p,String title,String kicker){
        label(p,kicker,11,GOLD,9).setTypeface(Typeface.MONOSPACE);
        label(p,title,25,WHITE,5).setTypeface(null,Typeface.BOLD);
    }
    private void clearForm(){
        firstSync=true;dirty=false;search.setText("");min.setText("");max.setText("");dirty=false;
    }
    private void render(){
        renderState();if(tab==1)renderLibrary();if(tab==3)renderHistory();
    }
    private void renderState(){
        badge.setText(online?(loading?"◌  正在同步":"●  已连接"):"○  未连接");
        badge.setTextColor(online?CYAN:DIM);
        if(state==null)return;
        boolean idle=state.phase.equals("IDLE"),active=state.phase.equals("ACTIVE"),pending=state.phase.equals("PENDING");
        if(online&&!loading&&tab==4&&step.equals("已通过"))display.setText("PING  →  PONG");
        phase.setText(idle?"等待指令":active?"待履行":pending?"收到新指令":state.phase.equals("TEST")?"诊断模式":"正在解码");
        body.setText(active?state.text:pending?"有一条未读指令":idle?"✳ ✳ ✳ ✳ ✳ ✳ ✳ ✳":"·  ·  ·");
        String when=state.min==0?"自动下发已关闭":library.isEmpty()?"指令库为空，暂停下发":
            idle?"预计 "+state.left+" 秒后下发":"当前指令处理完后继续";
        summary.setText(when);
        scheduleInfo.setText((state.min>0?state.min+" – "+state.max+" 秒\n":"")+when);
        if(!dirty&&state.min!=0){
            if(!min.getText().toString().equals(""+state.min))min.setText(""+state.min);
            if(!max.getText().toString().equals(""+state.max))max.setText(""+state.max);
            dirty=false;
        }
        next.setText(active?"重新查看":pending?"接收新指令":idle?"抽取一条指令":"请等待终端");
        enable(next,active||pending||(idle&&!library.isEmpty()));
        actions.setVisibility(active?View.VISIBLE:View.GONE);
        enable(randomPush,idle&&!library.isEmpty());
        stats.setText("已履行 "+state.done+"     跳过 "+state.skipped+"     履行率 "+state.rate());
        totals.setText("已履行 "+state.done+"     跳过 "+state.skipped);
        rate.setText(state.rate());
    }
    private void enable(Button b,boolean value){b.setEnabled(value);b.setAlpha(value?1f:.46f);}
    private void renderHistory(){
        records.removeAllViews();
        if(historyRows.isEmpty())label(records,"尚无记录",15,DIM,20);
        for(String item:historyRows){
            boolean done=item.startsWith("+");LinearLayout c=card(records,CARD);
            label(c,done?"✓  已履行":"→  已跳过",13,done?CYAN:GOLD,0);
            label(c,item.substring(1),16,WHITE,8);
        }
    }
    private void renderLibrary(){
        if(entries==null)return;
        entries.removeAllViews();String q=search.getText().toString().trim().toLowerCase(Locale.ROOT);
        int matches=0;int bytes=1;
        for(String item:library){
            bytes+=item.getBytes(java.nio.charset.StandardCharsets.UTF_8).length+1;
            if(!item.toLowerCase(Locale.ROOT).contains(q))continue;
            matches++;if(matches>limit)continue;
            LinearLayout c=card(entries,CARD);
            label(c,item,16,WHITE,0);
            LinearLayout tools=row(c,12);
            small(tools,"下发",true,()->confirm("下发这条指令？",item,()->act("PUSH "+item,"已下发")));
            small(tools,"编辑",false,()->edit(item,false));
            small(tools,"删除",false,()->confirm("从终端删除？",item,()->saveEntry(item,null)));
        }
        libraryCount.setText((q.isEmpty()?"共 "+library.size()+" 条":"匹配 "+matches+" / "+library.size())+"    ·    "+bytes+" / 3400 字节");
        if(matches>limit)button(entries,"再显示 20 条",false,12).setOnClickListener(v->{limit+=20;renderLibrary();});
        if(matches==0)label(entries,q.isEmpty()?"还没有指令，先添加一条吧。":"没有匹配的指令",15,DIM,18);
    }
    private void confirm(String title,String value,Runnable ok){
        Terminal.State shown=state;
        confirm=new android.app.AlertDialog.Builder(this).setTitle(title).setMessage(value)
            .setNegativeButton("取消",null).setPositiveButton("确认",(d,i)->{
                if(shown==null||!shown.sameTask(state)){toast("终端已变化，请重新确认");return;}
                ok.run();
            }).show();
    }
    private void dismissEditor(){if(editor!=null)editor.dismiss();}
    private void edit(String old,boolean once){
        if(loading||!online||editing||request!=null&&!request.op.equals("STATE")){toast("请等待设备同步");return;}
        ScrollView wrap=new ScrollView(this);LinearLayout p=new LinearLayout(this);
        p.setOrientation(LinearLayout.VERTICAL);p.setPadding(dp(18),dp(12),dp(18),dp(18));wrap.addView(p);
        p.setBackgroundColor(BG);
        label(p,once?"单次下发":old==null?"新增指令":"编辑指令",21,GOLD,0);
        EditText input=field(p,"例如：向{方向}走{步数}步",false);
        input.setSingleLine(false);input.setMinLines(3);input.setMaxLines(6);input.setGravity(Gravity.TOP);
        input.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        LinearLayout tokens=null;
        for(int i=0;i<6;i++){
            if(i%3==0)tokens=row(p,8);
            String token="{"+Terminal.VARIABLES[i]+"}";
            small(tokens,token,false,()->{
                int l=Math.max(0,input.getSelectionStart()),r=Math.max(0,input.getSelectionEnd());
                input.getText().replace(Math.min(l,r),Math.max(l,r),token);input.requestFocus();
            });
        }
        TextView count=label(p,"",13,DIM,14),preview=label(p,"",16,CYAN,6);
        Runnable update=()->{
            String t=input.getText().toString().trim();String error=Terminal.validate(t);
            count.setText(t.length()+" / 100   ·   随机预览，实际值由终端生成");
            preview.setText(error==null?Terminal.expand(t):error);preview.setTextColor(error==null?CYAN:RED);
        };
        watch(input,update);input.setText(old==null?"":old);input.setSelection(input.length());
        LinearLayout tools=row(p,12);
        small(tools,"填入示例",false,()->{input.setText("向{方向}走{步数}步，寻找一件{颜色}物品。");input.setSelection(input.length());});
        small(tools,"换个预览",false,update);
        if(old!=null)label(p,"修改后条目移到首位。保存期间需要同时容纳新旧两条。",13,DIM,12);
        LinearLayout buttons=row(p,16);small(buttons,"取消",false,this::dismissEditor);
        small(buttons,once?"立即下发":"保存",true,()->{
            String text=input.getText().toString().trim();String error=Terminal.validate(text);
            if(error!=null){toast(error);return;}
            if(text.equals(old)){dismissEditor();return;}
            if(once){
                if(state==null||!state.phase.equals("IDLE")){toast("请先处理当前指令");return;}
                act("PUSH "+text,"已下发");
            }else saveEntry(old,text);
        });
        editor=new android.app.AlertDialog.Builder(this).setView(wrap).show();
    }

    private int dp(int n){return Math.round(getResources().getDisplayMetrics().density*n);}
    private GradientDrawable box(int fill,int border,int radius){
        GradientDrawable b=new GradientDrawable();b.setCornerRadius(dp(radius));b.setColor(fill);
        if(border!=0)b.setStroke(dp(1),border);return b;
    }
    private void add(LinearLayout parent,View child,int top){
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);
        lp.topMargin=dp(top);parent.addView(child,lp);
    }
    private TextView label(LinearLayout p,String text,int size,int color,int top){
        TextView t=new TextView(this);t.setText(text);t.setTextSize(size);t.setTextColor(color);
        t.setLineSpacing(dp(2),1);add(p,t,top);return t;
    }
    private Button button(LinearLayout p,String text,boolean gold,int top){
        Button b=new Button(this);b.setText(text);b.setAllCaps(false);b.setTextSize(16);
        b.setTextColor(gold?BG:GOLD);b.setMinHeight(dp(50));b.setPadding(dp(10),dp(10),dp(10),dp(10));
        b.setBackground(box(gold?GOLD:CARD,gold?0:0xff71654e,12));
        add(p,b,top);return b;
    }
    private LinearLayout card(LinearLayout p,int fill){
        LinearLayout c=new LinearLayout(this);c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(18),dp(16),dp(18),dp(16));c.setBackground(box(fill,0xff30404c,18));add(p,c,18);return c;
    }
    @Override public void onCreate(Bundle saved){
        super.onCreate(saved);
        scroll=new ScrollView(this);
        LinearLayout shell=new LinearLayout(this);shell.setOrientation(LinearLayout.VERTICAL);shell.setBackgroundColor(BG);
        if(Build.VERSION.SDK_INT>=30)getWindow().setDecorFitsSystemWindows(false);
        shell.setOnApplyWindowInsetsListener((v,w)->{
            if(Build.VERSION.SDK_INT>=30){
                Insets i=w.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
                v.setPadding(i.left,i.top,i.right,Math.max(i.bottom,w.getInsets(WindowInsets.Type.ime()).bottom));
            }
            return w;
        });
        setContentView(shell);buildPages(shell);
        LinearLayout page=pages[4];heading(page,"设备连接","05   /   DEVICE");
        LinearLayout panel=card(page,INK);
        status=label(panel,"",18,CYAN,0);
        display=label(panel,"",20,CYAN,20);display.setGravity(Gravity.CENTER);display.setTypeface(Typeface.MONOSPACE);
        help=label(panel,"",14,DIM,19);
        stages=label(page,"",13,DIM,14);stages.setGravity(Gravity.CENTER);
        connect=button(page,"扫描终端",true,18);choices=new LinearLayout(this);
        choices.setOrientation(LinearLayout.VERTICAL);add(page,choices,0);
        test=button(page,"发送 PING 测试",false,10);
        known=label(page,"",13,DIM,12);
        forget=button(page,"忘记自动连接设备",false,8);
        forget.setOnClickListener(v->new android.app.AlertDialog.Builder(this)
            .setMessage("断开连接并删除本机的自动连接记录？系统和终端配对不会被删除。")
            .setNegativeButton("取消",null).setPositiveButton("忘记",(dialog,n)->forgetLocal()).show());
        auto.address=getPreferences(MODE_PRIVATE).getString("last","");
        showKnown();
        connect.setOnClickListener(v->{
            if(scanning!=null||link!=null||auto.pending){
                manualStop();close("已暂停","点击扫描可再次连接。");return;
            }
            auto.resume();scan();
        });
        test.setOnClickListener(v->ping(false));
        LinearLayout history=card(page,CARD);
        label(history,"通信日志   /   最新在前",14,GOLD,0);
        log=label(history,"",13,DIM,10);log.setTypeface(Typeface.MONOSPACE);log.setTextIsSelectable(true);
        button(history,"复制日志",false,14).setOnClickListener(v->{
            getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("AsterRelay",log.getText()));
            Toast.makeText(this,"已复制通信日志",Toast.LENGTH_SHORT).show();
        });
        label(page,"v5.2 开机自动广播。首次连接时在系统配对框输入终端显示的数字。若从旧版升级后出现错误 5，请先在系统蓝牙设置中取消旧配对。",13,DIM,16);
        BluetoothManager manager=getSystemService(BluetoothManager.class);
        adapter=manager==null?null:manager.getAdapter();
        IntentFilter filter=new IntentFilter(BluetoothDevice.ACTION_BOND_STATE_CHANGED);
        if(Build.VERSION.SDK_INT>=33)registerReceiver(pair,filter,Context.RECEIVER_EXPORTED);
        else registerReceiver(pair,filter);
        record("AsterRelay 0.3  /  Android "+Build.VERSION.RELEASE);
        message("等待连接","请打开终端，断开其他蓝牙客户端，然后扫描。",GOLD);
    }
    @Override protected void onStart(){
        super.onStart();foreground=true;
        if(online)schedulePoll();
        if(link==null&&scanning==null&&auto.allowed()&&permitted()){
            auto.resume();ui.post(retry);
        }
    }
    @Override protected void onStop(){
        foreground=false;ui.removeCallbacks(poll);ui.removeCallbacks(retry);auto.pending=false;
        if(scanning!=null){stopScan();message("扫描已暂停","返回前台后可重新连接。",DIM);}
        super.onStop();
    }
    private void record(String value){
        events.add(0,new SimpleDateFormat("HH:mm:ss",Locale.ROOT).format(new Date())+"  "+value);
        if(events.size()>35)events.remove(events.size()-1);
        log.setText(android.text.TextUtils.join("\n",events));
    }
    private void message(String title,String detail,int color){
        status.setText(title);status.setTextColor(color);help.setText(detail);
        display.setText(waiting?"PING  →  ···":title.equals("通信通过")?"PING  →  PONG":"✳ ✳ ✳ ✳ ✳ ✳ ✳ ✳");
        stages.setText((link!=null&&rx!=null?"✓ ":"")+"连接     ›     "+(ready?"✓ ":"")+"订阅     ›     "+(title.equals("通信通过")?"✓ ":"")+"回传");
        connect.setText(scanning!=null?"停止扫描":link!=null?"断开连接":"扫描终端");
        boolean ok=ready&&!waiting&&!writing;
        test.setEnabled(ok);test.setAlpha(ok?1f:.4f);
        test.setText(waiting?"等待终端回复…":"发送 PING 测试");
    }
    private void deadline(int seconds,Runnable action){
        int seq=++timer;ui.postDelayed(()->{if(timer==seq)action.run();},seconds*1000L);
    }
    private void stopScan(){
        if(scanning!=null){
            try{scanner.stopScan(scanning);}catch(RuntimeException ignored){}
            scanning=null;
        }
        ++timer;
    }
    private boolean permitted(){
        for(String p:permissions())if(checkSelfPermission(p)!=PackageManager.PERMISSION_GRANTED)return false;
        return true;
    }
    private String[] permissions(){
        return Build.VERSION.SDK_INT>=31?
            new String[]{Manifest.permission.BLUETOOTH_SCAN,Manifest.permission.BLUETOOTH_CONNECT}:
            new String[]{Manifest.permission.ACCESS_FINE_LOCATION};
    }
    @Override public void onRequestPermissionsResult(int id,String[] names,int[] grants){
        super.onRequestPermissionsResult(id,names,grants);
        if(id!=11)return;
        if(permitted())scan();
        else message("缺少扫描权限","请在应用权限中允许附近设备，Android 11 及以下请允许位置权限。",RED);
    }
    private void scan(){
        ui.removeCallbacks(retry);auto.pending=false;
        if(link!=null||scanning!=null||!foreground)return;
        looking=auto.allowed();
        if(adapter==null){message("未找到蓝牙适配器","请使用支持 BLE 的安卓手机。",RED);return;}
        if(!permitted()){requestPermissions(permissions(),11);return;}
        try{
            if(!adapter.isEnabled()){message("蓝牙未开启","请在系统设置打开蓝牙，再点击扫描。",GOLD);return;}
            scanner=adapter.getBluetoothLeScanner();
            if(scanner==null){message("蓝牙暂不可用","请稍后重试。",RED);return;}
            choices.removeAllViews();devices.clear();names.clear();services.clear();
            scanning=new ScanCallback(){
                @Override public void onScanResult(int type,ScanResult result){
                    if(scanning!=this)return;
                    ScanRecord ad=result.getScanRecord();if(ad==null)return;
                    List<ParcelUuid> ids=ad.getServiceUuids();
                    BluetoothDevice d=result.getDevice();
                    String addr=d.getAddress();
                    if("AsterRelay".equalsIgnoreCase(ad.getDeviceName()))names.add(addr);
                    if(ids!=null&&ids.contains(new ParcelUuid(Protocol.SERVICE)))services.add(addr);
                    if(!names.contains(addr)||!services.contains(addr)||devices.put(addr,d)!=null)return;
                    if(looking&&auto.matches(addr)){
                        record("找到上次的终端");open(d);return;
                    }
                    record("发现 AsterRelay  "+result.getRssi()+" dBm");
                    Button pick=button(choices,"连接 AsterRelay  ·  "+addr.substring(12),false,10);
                    pick.setOnClickListener(v->open(d));
                    message("发现终端","点击下方的「连接 AsterRelay」。",CYAN);
                }
                @Override public void onScanFailed(int code){
                    if(scanning!=this)return;
                    stopScan();record("扫描错误 "+code);message("扫描失败","请确认蓝牙可用。",RED);retryLater();
                }
            };
            record(looking?"搜索上次的终端":"开始扫描");message(looking?"正在自动连接":"正在扫描","请保持终端在附近，确认没有其他客户端占用。",GOLD);
            scanner.startScan(null,new ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(),scanning);
            deadline(14,()->{
                stopScan();
                if(devices.isEmpty()){
                    message("未发现终端","请确认终端已开机。Android 11 及以下还需打开系统定位。",RED);retryLater();
                }
                else message("请选择终端","点击设备名称连接。",CYAN);
            });
        }catch(RuntimeException e){failure(e);}
    }
    private void open(BluetoothDevice device){
        ui.removeCallbacks(retry);auto.pending=false;stopScan();choices.removeAllViews();
        try{
            step="连接";record("正在连接 GATT");
            link=device.connectGatt(this,false,callbacks,BluetoothDevice.TRANSPORT_LE);
            if(link==null){close("连接失败","请重新扫描。");return;}
            message("正在连接","请保持页面打开。",GOLD);
            deadline(20,()->close("连接超时","请确认终端附近没有其他客户端占用。"));
        }catch(RuntimeException e){failure(e);}
    }
    private void close(String title,String detail){
        stopScan();BluetoothGatt old=link;link=null;
        if(old!=null){
            try{old.disconnect();}catch(RuntimeException ignored){}
            try{old.close();}catch(RuntimeException ignored){}
        }
        resetManager();
        rx=null;ready=waiting=writing=bonding=false;protocol.reset();
        record(step+" · "+title);message(title,detail,GOLD);
        if(old!=null)retryLater();
    }
    private void failure(RuntimeException ex){
        close("操作失败 "+ex.getClass().getSimpleName(),"请检查蓝牙与附近设备权限，再重试。");
    }
    private void post(BluetoothGatt g,Runnable job){
        ui.post(()->{if(link==g&&!isDestroyed())try{job.run();}catch(RuntimeException e){failure(e);}});
    }
    private void subscribe(BluetoothGatt g){
        BluetoothGattService service=g.getService(Protocol.SERVICE);
        BluetoothGattCharacteristic tx=service==null?null:service.getCharacteristic(Protocol.TX);
        rx=service==null?null:service.getCharacteristic(Protocol.RX);
        BluetoothGattDescriptor desc=tx==null?null:tx.getDescriptor(Protocol.CCCD);
        if(rx==null||desc==null){close("找不到通信服务","请确认设备使用 AsterRelay v5 固件。");return;}
        step="订阅";record("已发现 RX / TX");
        message("正在订阅 TX","等待终端确认通知。",GOLD);
        if(!g.setCharacteristicNotification(tx,true)){close("无法开启通知","请重新连接。");return;}
        byte[] value=BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE;
        boolean ok;
        if(Build.VERSION.SDK_INT>=33)ok=g.writeDescriptor(desc,value)==BluetoothStatusCodes.SUCCESS;
        else{desc.setValue(value);ok=g.writeDescriptor(desc);}
        if(!ok){close("订阅未发出","请重新连接。");return;}
        deadline(15,()->close("订阅超时","请确认终端可用。"));
    }
    private void ping(boolean retry){
        if(link==null||!ready||writing||waiting||request!=null)return;
        ui.removeCallbacks(poll);
        retried=retry;waiting=writing=true;start=SystemClock.elapsedRealtime();protocol.reset();
        step="PING";record(retry?"配对后重试 PING":"发送 PING");
        message("等待 PONG","若系统弹出配对请求，请输入终端屏幕上的六位数字。也可查看系统通知栏。",GOLD);
        try{
            byte[] bytes=Protocol.ping();boolean ok;
            if(Build.VERSION.SDK_INT>=33)ok=link.writeCharacteristic(rx,bytes,BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT)==BluetoothStatusCodes.SUCCESS;
            else{rx.setWriteType(BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT);rx.setValue(bytes);ok=link.writeCharacteristic(rx);}
            if(!ok){pingFailed("系统未接受写入");return;}
            deadline(70,()->close("配对或写入超时","请检查系统配对提示后重连。"));
        }catch(RuntimeException e){failure(e);}
    }
    private void pingFailed(String why){
        ++timer;waiting=writing=false;record(why);schedulePoll();
        message("尚未收到 PONG","若配对已完成，请再点一次测试。若已断线，请重新连接。",RED);
    }
    private void receive(byte[] bytes){
        if(request!=null){
            try{request.feed(bytes);advance();}
            catch(IllegalArgumentException e){close("数据不完整","已停止操作，重连后请核对终端。");}
            return;
        }
        if(!waiting||!protocol.feed(bytes))return;
        ++timer;waiting=false;step="已通过";remember();
        long elapsed=SystemClock.elapsedRealtime()-start;
        record("收到 PONG · "+elapsed+" ms");
        message("通信通过","终端已回复。耗时 "+elapsed+" 毫秒，包含本次可能发生的配对等待。",CYAN);
        if(writing)deadline(6,()->close("写入确认超时","请重连后同步。"));
        else if(!online)beginSync();else schedulePoll();
    }
    private final BroadcastReceiver pair=new BroadcastReceiver(){
        @Override public void onReceive(Context context,Intent intent){
            BluetoothDevice d=intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
            if(link==null||!link.getDevice().equals(d)||!permitted())return;
            int b=intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE,-1);
            bonding=b==BluetoothDevice.BOND_BONDING;
            if(bonding){
                record("系统请求配对");
                if(waiting)message("请完成系统配对","在系统配对框输入屏幕上的六位数字。",GOLD);
            }else if(b==BluetoothDevice.BOND_BONDED){
                record("系统报告已绑定");
                if(ready&&waiting){
                    long attempt=start;
                    ui.postDelayed(()->{
                        if(link!=null&&waiting&&!writing&&!retried&&attempt==start){
                            waiting=false;ping(true);
                        }
                    },2500);
                }
            }else if(b==BluetoothDevice.BOND_NONE)record("系统报告未绑定");
        }
    };
    private final BluetoothGattCallback callbacks=new BluetoothGattCallback(){
        @Override public void onConnectionStateChange(BluetoothGatt g,int code,int state){
            post(g,()->{
                if(code!=0||state==BluetoothProfile.STATE_DISCONNECTED){
                    close("连接断开 · "+code,"若出现错误 5，请检查系统里是否有旧版配对记录。");return;
                }
                if(state==BluetoothProfile.STATE_CONNECTED){
                    step="服务发现";record("GATT 已连接");
                    message("正在发现服务","正在查找终端的蓝牙通信通道。",GOLD);
                    if(!g.discoverServices()){close("服务发现失败","请重新连接。");return;}
                    deadline(15,()->close("服务发现超时","请检查终端的蓝牙开关。"));
                }
            });
        }
        @Override public void onServicesDiscovered(BluetoothGatt g,int code){
            post(g,()->{if(code==0)subscribe(g);else close("发现服务失败 · "+code,"请重新连接。");});
        }
        @Override public void onDescriptorWrite(BluetoothGatt g,BluetoothGattDescriptor d,int code){
            post(g,()->{
                if(!Protocol.CCCD.equals(d.getUuid()))return;
                if(code!=0){close("订阅失败 · "+code,"请重连后再试。");return;}
                ++timer;ready=true;step="已订阅";record("TX 通知已开启");
                message("已连接 · 已订阅","正在自动测试。",CYAN);
                ping(false);
            });
        }
        @Override public void onCharacteristicWrite(BluetoothGatt g,BluetoothGattCharacteristic c,int code){
            post(g,()->{
                if(request!=null){
                    if(code!=0){close("分片写入失败 · "+code,"请重连核对设备，未重发操作。");return;}
                    request.writing=false;advance();return;
                }
                writing=false;record("RX 写入状态 "+code);
                if(!waiting){
                    if(step.equals("已通过")){++timer;test.setEnabled(true);test.setAlpha(1f);if(!online)beginSync();else schedulePoll();}
                    return;
                }
                if(code!=0){
                    if(bonding&&!retried){record("等待配对结束");return;}
                    pingFailed("写入未完成 · "+code);return;
                }
                deadline(8,()->pingFailed("等待 PONG 超时"));
            });
        }
        @Override public void onCharacteristicChanged(BluetoothGatt g,BluetoothGattCharacteristic c,byte[] value){
            if(Protocol.TX.equals(c.getUuid()))post(g,()->receive(value));
        }
        @Override public void onCharacteristicChanged(BluetoothGatt g,BluetoothGattCharacteristic c){
            byte[] v=c.getValue();if(v!=null)onCharacteristicChanged(g,c,v.clone());
        }
    };
    @Override public void onBackPressed(){
        if(online&&tab!=0&&!loading)switchPage(0);else super.onBackPressed();
    }
    @Override protected void onDestroy(){
        manualStop();unregisterReceiver(pair);close("已退出","");ui.removeCallbacksAndMessages(null);super.onDestroy();
    }
}
