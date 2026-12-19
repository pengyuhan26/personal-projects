package local.wechat.notices;

import android.app.*;
import android.app.KeyguardManager;
import android.content.*;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.hardware.biometrics.BiometricManager;
import android.hardware.biometrics.BiometricPrompt;
import android.os.*;
import android.provider.Settings;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.text.SimpleDateFormat;
import java.util.*;
import static local.wechat.notices.HistoryStore.Row;

public class MainActivity extends Activity {
    static final int INK=0xff162e26, MUTED=0xff526b63, GREEN=0xff08684d, LIGHT=0xffdcf3e8,
            BG=0xfff4f8f6, WHITE=0xffffffff, AMBER=0xff99511f, RED=0xffb53937;
    LinearLayout page;
    ListView list;
    TextView state,empty,all,recall,more;
    EditText search;
    final ArrayList<Row> rows=new ArrayList<>();
    final Rows adapter=new Rows();
    String bucket, name, query="",previous="";
    long at;
    boolean recalls,active,open,asking,settingsPage;
    int generation,limit=100;
    Dialog dialog;
    CancellationSignal auth;
    final Handler main=new Handler(Looper.getMainLooper());
    final Runnable update=this::refresh;
    final SimpleDateFormat clock=new SimpleDateFormat("MM-dd  HH:mm", Locale.CHINA);
    final SimpleDateFormat full=new SimpleDateFormat("yyyy-MM-dd  HH:mm:ss", Locale.CHINA);
    final SharedPreferences.OnSharedPreferenceChangeListener watch=(p,k)->status();

    int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    LinearLayout box(boolean horizontal){
        LinearLayout l=new LinearLayout(this);
        l.setOrientation(horizontal?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);
        if(horizontal) l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }
    GradientDrawable bg(int color,int radius){
        GradientDrawable d=new GradientDrawable(); d.setColor(color);d.setCornerRadius(dp(radius));return d;
    }
    TextView label(String s,int size,int color,boolean bold){
        TextView t=new TextView(this); t.setText(s);t.setTextSize(size);t.setTextColor(color);
        if(bold)t.setTypeface(Typeface.DEFAULT,Typeface.BOLD);return t;
    }
    TextView action(String s,boolean primary,Runnable r){
        TextView t=label(s,15,primary?WHITE:GREEN,true);
        t.setGravity(Gravity.CENTER);t.setPadding(dp(10),dp(9),dp(10),dp(9));t.setMinHeight(dp(46));
        t.setBackground(bg(primary?GREEN:LIGHT,13));t.setOnClickListener(v->r.run());
        t.setFocusable(true);return t;
    }
    void stretch(LinearLayout l,View v){ l.addView(v,new LinearLayout.LayoutParams(0,-2,1)); }
    void gap(LinearLayout l,int n){ l.addView(new Space(this),dp(n),dp(n)); }
    void toast(String s){ Toast.makeText(this,s,Toast.LENGTH_SHORT).show(); }
    void show(AlertDialog.Builder b){dialog=b.show();}
    SharedPreferences prefs(){return getSharedPreferences("recording",MODE_PRIVATE);}
    boolean locked(){return prefs().getBoolean("privacy",false);}
    @Override public void onCreate(Bundle b){
        super.onCreate(b);
        if(locked())getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        if(Build.VERSION.SDK_INT>=33)setRecentsScreenshotEnabled(false);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR |
                (Build.VERSION.SDK_INT>=26?View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR:0));
        getWindow().setStatusBarColor(BG);
        if(Build.VERSION.SDK_INT>=26)getWindow().setNavigationBarColor(BG);
        if(Build.VERSION.SDK_INT>=30)getWindow().setDecorFitsSystemWindows(false);
        page=box(false);page.setBackgroundColor(BG);
        page.setPadding(dp(18),dp(16),dp(18),dp(8));
        if(Build.VERSION.SDK_INT>=30)page.setOnApplyWindowInsetsListener((v,w)->{
            android.graphics.Insets i=w.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout()|WindowInsets.Type.ime());
            v.setPadding(i.left+dp(18),i.top+dp(14),i.right+dp(18),i.bottom+dp(6));return w;
        });
        setContentView(page);
    }
    @Override public void onResume(){
        super.onResume();active=true;
        HistoryListener.observe(this::refresh);
        ListenerStatus.times(this).registerOnSharedPreferenceChangeListener(watch);
        ListenerReconnect.start(this);
        if(!open && locked()){gate();if(!asking)authenticate();}
        else if(!open){open=true;display();}
        else refresh();
    }
    @Override public void onPause(){
        active=false;HistoryListener.observe(null);ListenerStatus.times(this).unregisterOnSharedPreferenceChangeListener(watch);
        super.onPause();
    }
    @Override public void onStop(){
        super.onStop();
        if(locked() && open){
            open=false; if(dialog!=null)dialog.dismiss();
            if(auth!=null)auth.cancel();
            asking=false; query=previous="";bucket=null;at=0;settingsPage=recalls=false;gate();
        }
    }
    @Override public void onDestroy(){
        if(auth!=null)auth.cancel();main.removeCallbacksAndMessages(null);generation++;super.onDestroy();
    }
    void gate(){
        generation++;rows.clear();page.removeAllViews();page.setGravity(Gravity.CENTER);
        page.addView(label("记录已锁定",24,INK,true));gap(page,18);
        page.addView(action("验证身份",true,this::authenticate));
    }
    void success(){
        asking=false;auth=null;
        if(isFinishing()||isDestroyed())return;
        if(!active){verified=true;return;}
        open=true;display();
    }
    boolean verified;
    void authenticate(){
        if(asking)return;
        if(verified){verified=false;success();return;}
        asking=true;
        if(Build.VERSION.SDK_INT>=30){
            auth=new CancellationSignal();
            new BiometricPrompt.Builder(this).setTitle("解锁微信通知记录")
                .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG|
                        BiometricManager.Authenticators.DEVICE_CREDENTIAL).build()
                .authenticate(auth,getMainExecutor(),new BiometricPrompt.AuthenticationCallback(){
                    public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult result){success();}
                    public void onAuthenticationError(int code,CharSequence msg){asking=false;auth=null; if(active)toast(msg.toString());}
                });
        } else {
            Intent i=getSystemService(KeyguardManager.class).createConfirmDeviceCredentialIntent("解锁通知记录",null);
            if(i==null){asking=false;toast("请先设置系统锁屏密码");return;}
            startActivityForResult(i,21);
        }
    }
    @Override protected void onActivityResult(int req,int result,Intent data){
        super.onActivityResult(req,result,data);
        if(req==21){asking=false;if(result==RESULT_OK)success();}
    }
    @Override public void onBackPressed(){
        if(open && (bucket!=null||settingsPage)){back();return;}
        if(open && !query.isEmpty()){search.setText("");return;}
        if(open && recalls){select(false);return;}
        super.onBackPressed();
    }
    void back(){
        if(bucket!=null)query=previous;
        bucket=null;at=0;settingsPage=false;display();
    }
    void display(){
        if(!open)return;
        if(search!=null && search.hasFocus()) getSystemService(android.view.inputmethod.InputMethodManager.class)
                .hideSoftInputFromWindow(search.getWindowToken(),0);
        generation++;limit=100; rows.clear();page.removeAllViews();page.setGravity(Gravity.NO_GRAVITY);
        list=null;state=null;search=null;
        LinearLayout top=box(true);
        if(bucket!=null||settingsPage){top.addView(action("‹ 返回",false,this::back));gap(top,10);}
        TextView title=label(settingsPage?"设置与诊断":bucket==null?"通知记录":name,bucket==null?26:21,INK,true);
        title.setSingleLine();title.setEllipsize(TextUtils.TruncateAt.END);stretch(top,title);
        if(settingsPage)top.addView(label("v1.6",14,MUTED,false));
        else if(bucket==null)top.addView(action("设置",false,()->{settingsPage=true;display();}));
        else top.addView(action("删除会话",false,()->erase(bucket,0)));
        page.addView(top);gap(page,10);
        if(settingsPage){settings();return;}
        if(bucket==null){
            state=label("",14,GREEN,true);state.setPadding(dp(2),0,0,dp(12));
            state.setOnClickListener(v->{settingsPage=true;display();});page.addView(state);
            LinearLayout tabs=box(true);
            all=action("全部会话",!recalls,()->select(false));recall=action("疑似撤回",recalls,()->select(true));
            stretch(tabs,all);gap(tabs,8);stretch(tabs,recall);page.addView(tabs);gap(page,10);
        } else if(at>0) {
            page.addView(label("提示及此前 5 分钟的记录 · 时间倒序",14,AMBER,true));
            gap(page,6); page.addView(action("查看完整会话",false,()->{at=0;query="";display();}));gap(page,8);
        }
        search=new EditText(this);search.setSingleLine();search.setTextSize(16);search.setTextColor(INK);
        search.setHintTextColor(MUTED);search.setBackground(bg(WHITE,14));search.setPadding(dp(14),dp(10),dp(14),dp(10));
        search.setMinHeight(dp(48));search.setHint(bucket==null?"搜索会话、发送人或正文":"搜索当前记录");
        search.setText(query);search.setSelection(query.length());search.setSaveEnabled(false);
        search.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH|0x1000000);
        search.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence t,int start,int c,int a){}
            public void afterTextChanged(Editable e){}
            public void onTextChanged(CharSequence t,int start,int b,int c){
                query=t.toString().trim();limit=100;generation++;rows.clear();adapter.notifyDataSetChanged();
                main.removeCallbacks(update);main.postDelayed(update,220);
            }
        });
        page.addView(search);gap(page,9);
        TextView note=label(at>0?"提示仅供参考，无法确定具体撤回了哪条消息。":
                bucket!=null?"最新消息在前 · 长按可删除单条记录":
                recalls?"按通知文字推测，点开查看前 5 分钟。":"点开会话查看详情 · 长按删除",13,MUTED,false);
        page.addView(note);gap(page,5);
        empty=label("",16,MUTED,false);empty.setGravity(Gravity.CENTER);empty.setPadding(0,dp(26),0,0);page.addView(empty);
        list=new ListView(this);list.setDivider(null);list.setVerticalScrollBarEnabled(false);
        more=action("加载更早的记录",false,()->{limit+=100;refresh();});
        LinearLayout footer=box(false);footer.addView(more);list.addFooterView(footer,null,false);
        list.setAdapter(adapter);
        list.setOnItemClickListener((parent,v,pos,id)->{
            if(pos>=rows.size())return;
            Row row=rows.get(pos);
            if(bucket==null){
                previous=query;if(recalls)query="";bucket=row.bucket;name=ConversationName.display(row.chat);
                at=recalls?row.stamp:0;display();
            }else if(row.recall && at==0){at=row.stamp;query="";display();}
        });
        list.setOnItemLongClickListener((parent,v,pos,id)->{
            if(pos>=rows.size())return false;
            Row r=rows.get(pos);erase(r.bucket,grouped()?0:r.id);return true;
        });
        page.addView(list,new LinearLayout.LayoutParams(-1,0,1));
        page.setFocusableInTouchMode(true);page.requestFocus();refresh();
    }
    boolean grouped(){return bucket==null&&!recalls&&query.isEmpty();}
    void select(boolean r){recalls=r;query="";display();}
    void erase(String key,long id){
        show(new AlertDialog.Builder(this).setTitle(key==null?"清空全部记录？":id>0?"删除这条记录？":"删除整个会话？")
            .setMessage("仅删除本机通知记录，不影响微信。删除后无法恢复。")
            .setNegativeButton("取消",null).setPositiveButton("删除",(d,w)->{
                HistoryStore.run(()->{
                    HistoryStore.get(this).erase(key,id);
                    main.post(()->{if(!open||isDestroyed())return;if(id==0&&bucket!=null)back();else refresh();toast("已删除");});
                });
            }));
    }
    void refresh(){
        if(!active||!open||isDestroyed())return;
        status();if(settingsPage||list==null)return;
        final int g=++generation,n=limit;final String k=bucket,q=query;final boolean r=recalls;final long t=at;
        HistoryStore.run(()->{
            HistoryStore db=HistoryStore.get(this);
            try{
                db.cleanAndSchedule();ArrayList<Row> data=db.read(k,q,r,t,n+1);
                main.post(()->{
                    if(g!=generation||!open||!active)return;
                    rows.clear();rows.addAll(data.subList(0,Math.min(data.size(),n)));
                    more.setVisibility(data.size()>n?View.VISIBLE:View.GONE);
                    empty.setText(rows.isEmpty()?(!q.isEmpty()?"没有匹配的记录":k!=null?"暂无记录":
                        r?"还没有识别到撤回提示":"暂无记录\n收到微信通知后会显示在这里"):"");
                    empty.setVisibility(rows.isEmpty()?View.VISIBLE:View.GONE);adapter.notifyDataSetChanged();
                });
            }catch(RuntimeException e){HistoryStore.failed=true;main.post(()->{if(g==generation)status();});}
        });
    }
    class Rows extends BaseAdapter{
        public int getCount(){return rows.size();}
        public Row getItem(int i){return rows.get(i);}
        public long getItemId(int i){return rows.get(i).id;}
        public View getView(int i,View convert,ViewGroup parent){
            Row r=rows.get(i);boolean group=grouped();
            LinearLayout outer=box(false);outer.setPadding(0,dp(4),0,dp(4));
            LinearLayout card=box(true);card.setBackground(bg(WHITE,15));card.setPadding(dp(13),dp(13),dp(13),dp(13));
            String who=ConversationName.display(r.chat);
            if(group){
                TextView icon=label(who.substring(0,who.offsetByCodePoints(0,1)),19,GREEN,true);
                icon.setGravity(Gravity.CENTER);icon.setBackground(bg(LIGHT,14));card.addView(icon,dp(44),dp(44));gap(card,12);
            }
            LinearLayout content=box(false),head=box(true);
            String sender=r.sender.equals(who)?"":r.sender;
            String meta=bucket==null?who:sender.isEmpty()?"消息":sender;
            TextView title=label(meta,group?17:15,INK,true);title.setSingleLine();title.setEllipsize(TextUtils.TruncateAt.END);
            stretch(head,title);gap(head,6);head.addView(label((bucket==null?clock:full).format(new Date(r.stamp)),12,MUTED,false));
            content.addView(head);gap(content,4);
            String body=(bucket==null&&!sender.isEmpty()?sender+"：":"")+(r.body.isEmpty()?"（通知未提供正文）":r.body);
            TextView text=label(body,group?15:16,r.recall?AMBER:group?MUTED:INK,false);
            if(group){text.setSingleLine();text.setEllipsize(TextUtils.TruncateAt.END);}
            content.addView(text);
            if(r.recall||r.expires>0){
                gap(content,5);content.addView(label((r.recall?"疑似撤回  ":"")+(r.expires>0?"临时保存":""),12,r.recall?AMBER:GREEN,true));
            }
            stretch(card,content);outer.addView(card);return outer;
        }
    }
void settings(){
        ScrollView scroll=new ScrollView(this);LinearLayout l=box(false);scroll.addView(l);
        page.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        state=label("",15,INK,false);state.setOnClickListener(v->permission());state.setLineSpacing(dp(4),1);state.setBackground(bg(WHITE,15));
        state.setPadding(dp(15),dp(14),dp(15),dp(14));l.addView(state);gap(l,10);
        LinearLayout actions=box(true);
        stretch(actions,action("通知使用权",true,this::permission));gap(actions,8);
        stretch(actions,action("立即重连",false,()->{
            if(HistoryListener.connected)toast("监听已连接");
            else if(!HistoryListener.authorized(this))permission();
            else{ListenerReconnect.retry(this);toast("已向系统请求重连");}
        }));l.addView(actions);gap(l,14);
        option(l,"常驻模式","持续显示连接状态，断开后自动重试。系统仍可能终止应用。",BackgroundMode.running(),()->{
            if(BackgroundMode.running())stopService(new Intent(this,BackgroundMode.class));
            else if(!HistoryListener.authorized(this)){permission();return;}
            else try {
                Intent i=new Intent(this,BackgroundMode.class);
                if(Build.VERSION.SDK_INT>=26)startForegroundService(i);else startService(i);
                if(Build.VERSION.SDK_INT>=33&&checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=0)
                    requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS},7);
            }catch(RuntimeException e){toast("系统未允许常驻运行");}
            main.postDelayed(()->{if(open&&settingsPage)display();},450);
        });
        option(l,"临时保留 5 分钟","仅作用于新记录。识别到较可信的撤回提示时，保留该会话此前 5 分钟的记录。关闭后新记录长期保存。",
            prefs().getBoolean("temporary",false),()->{
                prefs().edit().putBoolean("temporary",!prefs().getBoolean("temporary",false)).apply();display();
            });
        option(l,"隐私锁","离开应用后再次进入时，使用系统生物识别或锁屏密码验证。",locked(),()->{
            if(!locked()&&!getSystemService(KeyguardManager.class).isDeviceSecure()){toast("请先设置手机锁屏密码");return;}
            boolean enable=!locked();prefs().edit().putBoolean("privacy",enable).apply();
            if(enable){
                getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
                open=false;gate();authenticate();
            }else {
                getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
                display();
            }
        });
        TextView clear=action("清空全部记录",false,()->erase(null,0));clear.setTextColor(RED);clear.setBackground(bg(0xffffe9e6,13));
        l.addView(clear);gap(l,14);
        l.addView(label("仅保存微信通知提供的内容。未显示正文、未发出通知或监听断开时，可能无法记录。若长时间等待连接，可关闭并重新开启通知使用权。",14,MUTED,false));
        gap(l,20);status();
    }
    void option(LinearLayout l,String title,String tip,boolean enabled,Runnable toggle){
        LinearLayout panel=box(false);panel.setBackground(bg(WHITE,14));panel.setPadding(dp(14),dp(10),dp(14),dp(13));
        LinearLayout row=box(true);stretch(row,label(title,16,INK,true));
        Switch s=new Switch(this);s.setChecked(enabled);s.setClickable(false);s.setFocusable(false);s.setMinHeight(dp(38));row.addView(s);
        panel.addView(row);panel.addView(label(tip,13,MUTED,false));panel.setOnClickListener(v->toggle.run());panel.setFocusable(true);
        l.addView(panel);gap(l,10);
    }
    void permission(){
        try{startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));}
        catch(ActivityNotFoundException e){toast("请在系统设置中搜索“通知使用权”");}
    }
    String when(String k){long x=ListenerStatus.times(this).getLong(k,0);return x==0?"暂无":full.format(new Date(x));}
    void status(){
        if(!open||state==null||!active)return;
        boolean ok=HistoryListener.connected;
        String text=ok?"监听已连接":HistoryListener.authorized(this)?"等待系统连接":settingsPage?"未授权 · 点此设置":"未授权 · 打开设置";
        if(HistoryStore.failed)text="记录处理异常，请检查可用空间";
        state.setTextColor(ok&&!HistoryStore.failed?GREEN:AMBER);
        if(!settingsPage)state.setText(text+"   ·   "+(prefs().getBoolean("temporary",false)?"临时 5 分钟":"保留全部"));
        else state.setText(text+(BackgroundMode.running()?"  ·  常驻中":"")+
            "\n最近收到   "+when(ListenerStatus.RECEIVED)+"\n最近保存   "+when(ListenerStatus.SAVED)+
            "\n最近连接   "+when(ListenerStatus.CONNECTED)+"\n最近重连   "+when(ListenerStatus.RECONNECTED)+
            "\n最近断开   "+when(ListenerStatus.DISCONNECTED));
    }
}

