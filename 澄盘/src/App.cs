using System;
using System.Collections.Generic;
using System.Linq;
using System.IO;
using System.Net;
using System.Threading.Tasks;
using System.Globalization;
using System.Reflection;
using System.Runtime.InteropServices;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Input;
using System.Windows.Media;
using System.Windows.Media.Imaging;
using System.Windows.Interop;
using System.Windows.Markup;
using System.Windows.Shell;
using System.Windows.Threading;
using System.Web.Script.Serialization;

class Preferences {
    public Dictionary<string,string> List = new Dictionary<string,string>{
        {"sz300750","宁德时代"},{"sh600519","贵州茅台"},{"sz002594","比亚迪"},{"sh688981","中芯国际"},{"sz000001","平安银行"},{"bj920001","纬达光电"}};
    public string Selected="sz300750";
    public int Seconds=5;
    public double Alpha=90;
    public bool Mini=false, Pin=false, FloatPin=true;
}
partial class ChengPan {
    [DllImport("dwmapi.dll")] static extern int DwmSetWindowAttribute(IntPtr hwnd,int attr,ref int value,int size);
    [DllImport("dwmapi.dll")] static extern int DwmExtendFrameIntoClientArea(IntPtr hwnd,ref ThicknessInt margin);
    [StructLayout(LayoutKind.Sequential)] struct ThicknessInt { public int left,right,top,bottom; }
    readonly Window w;
    Preferences cfg=new Preferences();
    readonly Dictionary<string,Quote> data=new Dictionary<string,Quote>();
    HashSet<string> ok=new HashSet<string>();
    Dictionary<string,string> hits=null;
    readonly DispatcherTimer tick=new DispatcherTimer(),typing=new DispatcherTimer();
    DateTime next=DateTime.MinValue,last,chartNext;
    bool busy,editing,saveError,preview,offline,loaded,wasActive;
    int period,chartTicket,queryTicket;
    Series chart;
    string chartStatus="正在加载走势";
    string path=Path.Combine(AppDomain.CurrentDomain.BaseDirectory,"自选与设置.json");
    string selected{get{return cfg.Selected;}}
    T V<T>(string key) where T:class{return (T)w.FindName(key);}
    Button B(string key){return V<Button>(key);}
    TextBlock T(string key){return V<TextBlock>(key);}
    TextBox query{get{return V<TextBox>("Query");}}
    static Brush Hex(string color){return (Brush)new BrushConverter().ConvertFromString(color);}
    static readonly Brush blue=Hex("#365FE8"),ink=Hex("#172540"),muted=Hex("#687C96"),rise=Hex("#E33858"),fall=Hex("#00896B");
    static Brush ColorFor(double d){return d>0?rise:d<0?fall:muted;}
    static string Price(double n){return n>0?n.ToString("0.00"):"—";}
    static string Signed(double n){return n.ToString("+0.00;-0.00;0.00");}
    static Visibility Show(bool b){return b?Visibility.Visible:Visibility.Collapsed;}
    static TextBlock Label(string value,double size,Brush brush,bool heavy=false){
        return new TextBlock{Text=value,FontSize=size,Foreground=brush,FontWeight=heavy?FontWeights.SemiBold:FontWeights.Normal,
            VerticalAlignment=VerticalAlignment.Center,TextTrimming=TextTrimming.CharacterEllipsis};
    }
    static Button ActionButton(string text,Action action){
        var b=new Button{Content=text,FontSize=13};
        b.Click+=(s,e)=>action();return b;
    }
    [STAThread] static int Main(string[] args){
        try{
            System.Threading.Thread.CurrentThread.CurrentCulture=CultureInfo.InvariantCulture;
            ServicePointManager.SecurityProtocol=SecurityProtocolType.Tls12;
            if(args.Length==2&&args[0]=="--import-daily")return Daily.Import(args[1]);
            if(args.Length==2&&args[0]=="--stage-daily")return Daily.Import(args[1],true);
            if(args.Length==1&&args[0]=="--daily")return Daily.Command();
            if(args.Length==1&&args[0]=="--wide")return EndOfDay.Update(s=>{});
            if(args.Length==1&&args[0]=="--track")return EndOfDay.Update(s=>{},true);
            if(args.Length==1&&args[0]=="--init-paper")return InitPaperOnly();
            var app=new Application();
            var cp=new ChengPan(args);
            return app.Run(cp.w);
        }catch(Exception e){File.WriteAllText(Path.Combine(AppDomain.CurrentDomain.BaseDirectory,"error.log"),e.ToString());return 1;}
    }
    void Load(){
        if(!File.Exists(path))return;
        try{
            var p=new JavaScriptSerializer().Deserialize<Preferences>(File.ReadAllText(path));
            if(p.List.Count>60||p.List.Any(k=>!Market.Valid(k.Key)||string.IsNullOrEmpty(k.Value)))throw new FormatException();
            if(!p.List.ContainsKey(p.Selected??""))p.Selected=p.List.Keys.FirstOrDefault()??"";
            if(!new[]{3,5,10,30}.Contains(p.Seconds))p.Seconds=5;
            p.Alpha=Math.Min(100,Math.Max(72,p.Alpha));cfg=p;
        }catch{saveError=true;path=path+".recovered";}
    }
    void Save(){
        try{
            File.WriteAllText(path+".tmp",new JavaScriptSerializer().Serialize(cfg));
            if(File.Exists(path))File.Replace(path+".tmp",path,null);else File.Move(path+".tmp",path);
        }catch{saveError=true;}
    }
    ChengPan(string[] args){
        preview=args.Contains("--preview");offline=args.Contains("--offline");
        if(preview)path=Path.Combine(AppDomain.CurrentDomain.BaseDirectory,"preview-settings.json");
        else Load();
        using(var s=Assembly.GetExecutingAssembly().GetManifestResourceStream("View.xaml"))w=(Window)XamlReader.Load(s);
        using(var s=Assembly.GetExecutingAssembly().GetManifestResourceStream("Logo.png"))
            V<Image>("Logo").Source=BitmapFrame.Create(s,BitmapCreateOptions.None,BitmapCacheOption.OnLoad);
        WindowChrome.SetWindowChrome(w,new WindowChrome{CaptionHeight=0,ResizeBorderThickness=new Thickness(6),GlassFrameThickness=new Thickness(0),CornerRadius=new CornerRadius(0)});
        w.SourceInitialized+=(s,e)=>{
            if(preview){w.ShowInTaskbar=false;w.Left=-12000;w.Top=-12000;return;}
            IntPtr h=new WindowInteropHelper(w).Handle;
            int round=2,acrylic=3;
            DwmSetWindowAttribute(h,33,ref round,4);
            if(DwmSetWindowAttribute(h,38,ref acrylic,4)==0){
                var margin=new ThicknessInt{left=-1,right=-1,top=-1,bottom=-1};
                HwndSource.FromHwnd(h).CompositionTarget.BackgroundColor=Colors.Transparent;
                DwmExtendFrameIntoClientArea(h,ref margin);
            }else w.Background=Brushes.White;
        };
        if(preview){w.WindowStartupLocation=WindowStartupLocation.Manual;w.Left=-12000;w.Top=-12000;}
        V<Grid>("Header").MouseLeftButtonDown+=(s,e)=>{if(e.LeftButton==MouseButtonState.Pressed)w.DragMove();};
        B("Quit").Click+=(s,e)=>w.Close();
        B("Minimize").Click+=(s,e)=>w.WindowState=WindowState.Minimized;
        B("Mini").Click+=(s,e)=>{cfg.Mini=!cfg.Mini;Mode();Save();if(!cfg.Mini)LoadChart();};
        B("Pin").Click+=(s,e)=>{if(cfg.Mini)cfg.FloatPin=!cfg.FloatPin;else cfg.Pin=!cfg.Pin;Pin();Save();};
        B("Settings").Click+=(s,e)=>{Options();V<Grid>("Shade").Visibility=Visibility.Visible;};
        B("Done").Click+=(s,e)=>CloseOptions();
        V<Grid>("Shade").MouseDown+=(s,e)=>{if(e.OriginalSource==s)CloseOptions();};
        V<Slider>("Alpha").Value=cfg.Alpha;
        V<Slider>("Alpha").ValueChanged+=(s,e)=>{cfg.Alpha=e.NewValue;Opacity();};
        InitResearch();
        InitBooks();
        InitDaily();
        B("Refresh").Click+=(s,e)=>{if(research){if(scanToken==null)StartScan();return;}Refresh();LoadChart();};
        B("Edit").Click+=(s,e)=>{query.Clear();editing=!editing;Rows();};
        B("Clear").Click+=(s,e)=>query.Clear();
        typing.Interval=TimeSpan.FromMilliseconds(320);typing.Tick+=(s,e)=>{typing.Stop();Search();};
        query.TextChanged+=(s,e)=>{
            queryTicket++;typing.Stop();editing=false;hits=null;
            V<TextBlock>("Hint").Visibility=Show(query.Text.Length==0);B("Clear").Visibility=Show(query.Text.Length!=0);
            if(query.Text.Trim()!="")typing.Start();Rows();
        };
        query.KeyDown+=(s,e)=>{if(e.Key==Key.Enter){if(hits!=null&&hits.Count>0)Choose(hits.First());else {typing.Stop();Search();}}};
        w.PreviewKeyDown+=(s,e)=>{
            if(dailyOpen&&!V<Grid>("Shade").IsVisible){
                if(e.Key==Key.Escape){OpenPage(false);e.Handled=true;return;}
                if(e.Key==Key.F5){ReloadWide();e.Handled=true;return;}
                if(Keyboard.Modifiers==ModifierKeys.Control&&e.Key==Key.F)OpenPage(false);
            }
            if(bookOpen&&!V<Grid>("Shade").IsVisible){
                if(e.Key==Key.Escape){OpenPage(false);e.Handled=true;return;}
                if(e.Key==Key.F5){CheckBook();e.Handled=true;return;}
                if(Keyboard.Modifiers==ModifierKeys.Control&&e.Key==Key.F)OpenPage(false);
            }
            if(V<Grid>("Audit").Visibility==Visibility.Visible){
                if(e.Key==Key.Escape)V<Grid>("Audit").Visibility=Visibility.Collapsed;
                if(e.Key==Key.Escape||e.Key==Key.F5)e.Handled=true;
                return;
            }
            if(research && !V<Grid>("Shade").IsVisible && e.Key==Key.Escape){OpenPage(false);e.Handled=true;return;}
            if(research && Keyboard.Modifiers==ModifierKeys.Control&&e.Key==Key.F)OpenPage(false);
            if(e.Key==Key.Escape){if(V<Grid>("Shade").IsVisible)CloseOptions();else {editing=false;query.Clear();Rows();}}
            if(Keyboard.Modifiers==ModifierKeys.Control&&e.Key==Key.F){query.Focus();query.SelectAll();}
            if(e.Key==Key.F5)B("Refresh").RaiseEvent(new RoutedEventArgs(Button.ClickEvent));
        };
        V<Canvas>("Plot").SizeChanged+=(s,e)=>Draw();
        V<Canvas>("Plot").MouseMove+=(s,e)=>Hover(e.GetPosition(V<Canvas>("Plot")).X);
        V<Canvas>("Plot").MouseLeave+=(s,e)=>ClearHover();
        tick.Interval=TimeSpan.FromSeconds(1);
        tick.Tick+=(s,e)=>{
            BookTick();
            DailyTick();
            bool active=Market.Active(Market.Now);
            bool transition=wasActive!=active;
            wasActive=active;
            if(transition||Market.Now>=next)Refresh();
            if(transition||(Market.Now>=chartNext&&active))LoadChart();
        };
        w.Closed+=(s,e)=>{if(scanToken!=null)scanToken.Cancel();tick.Stop();typing.Stop();if(!preview)Save();};
        Mode();Periods();
        w.Loaded+=async (s,e)=>{
            loaded=true;
            if(preview){if(args.Contains("--observe"))await DailyPreview();else if(args.Contains("--books"))await BooksPreview();else if(args.Contains("--research"))await ResearchPreview();else await Preview();return;}
            w.Title="澄盘 1.4 · A 股自选";
            wasActive=Market.Active(Market.Now);tick.Start();Refresh();LoadChart();
            if(!cfg.Mini&&args.Contains("--observe"))OpenDaily();
        };
    }
    void Opacity(){V<Grid>("Wash").Opacity=preview?1:cfg.Alpha/100.0;w.Opacity=preview?1:cfg.Alpha/100;}
    void Pin(){
        w.Topmost=!preview&&(cfg.Mini?cfg.FloatPin:cfg.Pin);
        B("Pin").Background=(cfg.Mini?cfg.FloatPin:cfg.Pin)?Hex("#B5FFFFFF"):Brushes.Transparent;
        B("Pin").Foreground=(cfg.Mini?cfg.FloatPin:cfg.Pin)?blue:ink;
        B("Pin").ToolTip=(cfg.Mini?cfg.FloatPin:cfg.Pin)?"取消置顶":"窗口置顶";
    }
    double mainWidth=1010,mainHeight=680,smallWidth=344,smallHeight=482;
    void Mode(){
        bool m=cfg.Mini;
        if(m&&(research||bookOpen||dailyOpen))OpenPage(false);
        V<Border>("Pages").Visibility=Show(!m);
        if(loaded){
            if(m){mainWidth=w.ActualWidth;mainHeight=w.ActualHeight;}
            else{smallWidth=w.ActualWidth;smallHeight=w.ActualHeight;}
        }
        w.MinWidth=m?328:910;w.MinHeight=m?335:608;
        w.Width=m?smallWidth:mainWidth;w.Height=m?smallHeight:mainHeight;
        if(!preview&&loaded){
            var a=SystemParameters.WorkArea;
            if(w.Left>=a.Left&&w.Left<a.Right)w.Left=Math.Max(a.Left,Math.Min(w.Left,a.Right-w.Width));
            if(w.Top>=a.Top&&w.Top<a.Bottom)w.Top=Math.Max(a.Top,Math.Min(w.Top,a.Bottom-w.Height));
        }
        V<Grid>("Shell").Margin=new Thickness(m?10:20,0,m?10:20,0);
        V<RowDefinition>("HeaderHeight").Height=new GridLength(m?52:74);
        V<ColumnDefinition>("Sidebar").Width=m?new GridLength(1,GridUnitType.Star):new GridLength(310);
        V<ColumnDefinition>("MainColumn").Width=m?new GridLength(0):new GridLength(1,GridUnitType.Star);
        foreach(var name in new[]{"MarketTag","StatusBox","Detail","LeftTitle"})V<FrameworkElement>(name).Visibility=Show(!m);
        B("Mini").Content=m?"\uE740":"\uEE49";B("Mini").ToolTip=m?"展开完整窗口":"切换悬浮窗";
        V<Image>("Logo").Width=V<Image>("Logo").Height=m?27:35;
        editing=false;query.Clear();Pin();Opacity();Render();
    }
    void Options(){
        var p=V<StackPanel>("Intervals");p.Children.Clear();
        foreach(int val in new[]{3,5,10,30}){
            var b=ActionButton(val+" 秒",()=>{cfg.Seconds=val;Options();next=Market.Now;});
            b.Width=61;b.Height=32;b.Background=val==cfg.Seconds?blue:Brushes.Transparent;
            b.Foreground=val==cfg.Seconds?Brushes.White:ink;p.Children.Add(b);
        }
    }
    void CloseOptions(){V<Grid>("Shade").Visibility=Visibility.Collapsed;Save();Render();}
    async void Search(){
        string key=query.Text.Trim().ToLowerInvariant();int n=++queryTicket;
        if(key=="")return;
        var local=cfg.List.Where(k=>k.Value.Contains(key)||k.Key.Contains(key)).ToDictionary(k=>k.Key,k=>k.Value);
        try{
            var remote=await Task.Run(()=>Market.Search(key));
            foreach(var p in remote)local[p.Key]=p.Value;
        }catch{}
        if(n==queryTicket){hits=local;Rows();}
    }
    void Choose(KeyValuePair<string,string> item){
        bool add=!cfg.List.ContainsKey(item.Key);
        if(add&&cfg.List.Count>=60){MessageBox.Show(w,"自选已满 60 只，请先移除一只。","澄盘");return;}
        cfg.List[item.Key]=item.Value;
        query.Clear();Select(item.Key);if(add)Refresh();
    }
    void Select(string id){
        bool changed=id!=selected;
        cfg.Selected=id;
        if(changed)chart=null;
        if(cfg.Mini){cfg.Mini=false;Mode();}
        Save();Render();LoadChart();
    }
    void Remove(string id){
        cfg.List.Remove(id);data.Remove(id);ok.Remove(id);
        if(selected==id){cfg.Selected=cfg.List.Keys.FirstOrDefault()??"";chart=null;LoadChart();}
        if(cfg.List.Count==0)editing=false;
        Save();Render();
    }
    bool Stale(string id){
        if(!ok.Contains(id)||!data.ContainsKey(id))return true;
        var t=Market.Now;var q=data[id];
        return Market.Active(t)&&((t-last).TotalSeconds>Math.Max(25,cfg.Seconds*2+6)||(t-q.Time).TotalSeconds>Math.Max(60,cfg.Seconds*3));
    }
    void Rows(){
        var rows=V<StackPanel>("Rows");rows.Children.Clear();
        bool searching=query.Text.Trim()!="";
        V<Grid>("Columns").Visibility=Show(!searching);
        T("Count").Text=cfg.List.Count.ToString();B("Edit").Content=editing?"完成":"编辑";
        B("Edit").Visibility=Show(!searching);T("Pct").Text=editing?"管理":"涨跌幅";
        Action<string> note=msg=>{var l=Label(msg,13,muted);l.Margin=new Thickness(10,18,0,0);rows.Children.Add(l);};
        if(searching&&hits==null){note("正在搜索…");return;}
        var list=searching?hits:cfg.List;
        if(list.Count==0){note(searching?"没有结果，请尝试六位 A 股代码":"搜索股票，添加到自选");return;}
        foreach(var p in list){
            string id=p.Key;
            var grid=new Grid{Height=cfg.Mini?46:64};
            var names=new StackPanel{VerticalAlignment=VerticalAlignment.Center,Margin=new Thickness(0,0,searching?72:149,0)};
            names.Children.Add(Label(p.Value,cfg.Mini?14:15,ink,true));
            if(!cfg.Mini||searching)names.Children.Add(Label(id.Substring(2)+"  "+id.Substring(0,2).ToUpperInvariant(),11.5,muted));
            grid.Children.Add(names);
            var button=ActionButton("",()=>{
                if(searching)Choose(p);else if(editing)Remove(id);else Select(id);
            });
            button.HorizontalContentAlignment=HorizontalAlignment.Stretch;button.Padding=new Thickness(11,0,9,0);
            button.Margin=new Thickness(0,1,0,1);button.Content=grid;
            if(id==selected&&!searching&&!cfg.Mini)button.Background=Hex("#D6E6FF");
            Quote q;data.TryGetValue(id,out q);
            bool stale=Stale(id);Brush c=stale||q==null||!q.Comparable?muted:ColorFor(q.Change);
            if(!searching){
                var price=Label(q==null?"—":Price(q.Price),15,stale?muted:ink,true);
                price.HorizontalAlignment=HorizontalAlignment.Right;price.Margin=new Thickness(0,0,84,0);grid.Children.Add(price);
                if(q!=null)button.ToolTip=q.Source+"  "+q.Time.ToString("MM-dd HH:mm:ss")+(stale?"  数据可能过期":"");
            }
            string value=searching?(cfg.List.ContainsKey(id)?"查看":"＋ 添加"):editing?"移除":q==null?"—":!q.Comparable?"暂无":Signed(q.Percent)+"%";
            var txt=Label(value,13,searching?blue:editing?rise:c,true);txt.HorizontalAlignment=HorizontalAlignment.Center;
            var badge=new Border{Child=txt,CornerRadius=new CornerRadius(8),Width=74,Height=28,HorizontalAlignment=HorizontalAlignment.Right,
                VerticalAlignment=VerticalAlignment.Center,Background=Hex(editing||(!searching&&c==rise)?"#FFE4EB":!searching&&c==fall?"#D6F5EC":"#BCE5EBF7")};
            grid.Children.Add(badge);rows.Children.Add(button);
        }
    }
}
