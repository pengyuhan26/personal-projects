using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Threading.Tasks;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Media;
using System.Diagnostics;

partial class ChengPan {
    bool dailyOpen,showQuant,collecting;
    string selectedDay="",stamp="",dailyStatus="";
    int unreadable;
    DateTime pollAt,collectAt;
    Dictionary<string,DailyReport> archive=new Dictionary<string,DailyReport>();
    void InitDaily(){
        B("DailyTab").Click+=(s,e)=>OpenDaily();
        B("DailyReload").Click+=(s,e)=>ReloadWide();
        B("Editorial").Click+=(s,e)=>{wideTab="";showQuant=false;DisplayDay();};
        B("Numerical").Click+=(s,e)=>{wideTab="";showQuant=true;DisplayDay();};
        foreach(string key in new[]{"WideTab","BriefTab","TrackTab"})B(key).Click+=(s,e)=>{wideTab=key;DisplayDay();};
    }
    void OpenDaily(){
        OpenPage(false);dailyOpen=true;
        V<Grid>("QuotesPage").Visibility=V<Grid>("QuoteFooter").Visibility=V<Border>("StatusBox").Visibility=Visibility.Collapsed;
        B("QuotesTab").Background=Brushes.Transparent;B("QuotesTab").Foreground=muted;
        B("DailyTab").Background=Brushes.White;B("DailyTab").Foreground=blue;
        V<Grid>("DailyPage").Visibility=T("DailyFoot").Visibility=Visibility.Visible;
        selectedDay="";wideTab="WideTab";ReadDaily(true);
    }
    void DailyTick(){
        var now=Market.Now;
        if(now.TimeOfDay>=new TimeSpan(16,30,0)&&!offline&&!preview&&!wideRunning&&now>=wideCheck){
            wideCheck=now.AddMinutes(30);
            if(!EndOfDay.Ready(EndOfDay.Day()))RunWide();
        }
        if(dailyOpen&&now>=pollAt){pollAt=now.AddSeconds(10);ReadDaily(false);}
        if(collecting||now<collectAt||scanToken!=null||runningBook||offline||preview)return;
        if(now.Hour<16&&!dailyOpen)return;
        collectAt=now.AddMinutes(30);
        if(File.Exists(Daily.FileFor(Daily.Target(now),true)))return;
        if(now.Hour<16&&Market.Active(now))return;
        CollectDaily();
    }
    async void CollectDaily(){
        if(collecting||preview)return;
        collecting=true;dailyStatus="正在生成收盘量化快照…";HintDaily();
        try{
            var pool=Ranking.Pool(cfg.List.Keys);
            int status=await Task.Run(()=>Daily.Run(pool));
            dailyStatus=status==0?"":status==4?"该日暂无完整日线，保留历史记录。":"暂时无法生成快照，请稍后再试。";
        }catch{dailyStatus="快照更新失败，历史记录仍可查看。";}
        finally{collecting=false;collectAt=Market.Now.AddMinutes(30);}
        if(dailyOpen)ReadDaily(true);
    }
    void HintDaily(){
        if(wideMessage!=""){T("DailyHint").Text=wideMessage;return;}
        T("DailyHint").Text=unreadable>0?"已忽略 "+unreadable+" 份无效报告，请检查文件。":
            dailyStatus!=""?dailyStatus:"按交易日归档，自动读取本地更新。";
    }
    void ReadDaily(bool force){
        try{
            Directory.CreateDirectory(Daily.Root);
            var files=new DirectoryInfo(Daily.Root).GetFiles("*.json").OrderByDescending(f=>f.Name).ToArray();
            var more=Directory.Exists(Wide.Root)?new DirectoryInfo(Wide.Root).GetFiles("*.json"):new FileInfo[0];
            string now=string.Join("|",files.Concat(more).Select(f=>f.Name+"-"+f.LastWriteTimeUtc.Ticks+"-"+f.Length))+"#"+File.GetLastWriteTimeUtc(Tracking.FileName).Ticks;
            if(!force&&now==stamp)return;
            stamp=now;unreadable=0;
            var latest=AllDates().FirstOrDefault();
            bool follow=selectedDay==""||latest==null||selectedDay==latest;
            wideDays.Clear();
            foreach(var file in more)try{var entry=Wide.Read(file.FullName);wideDays[entry.day]=entry;}catch{unreadable++;}
            var fresh=new Dictionary<string,DailyReport>();
            foreach(var f in files){
                try{
                    bool local=f.Name.EndsWith(".quant.json");
                    var r=Daily.Load(f.FullName);
                    if(!Daily.Valid(r,local)||f.Name!=Path.GetFileName(Daily.FileFor(r.tradeDate,local)))throw new InvalidDataException();
                    fresh[r.tradeDate+(local?"Q":"R")]=r;
                }catch{unreadable++;}
            }
            var dates=fresh.Values.Select(v=>v.tradeDate).Concat(wideDays.Keys).Distinct().OrderByDescending(x=>x).ToArray();
            var next=follow||!dates.Contains(selectedDay)?dates.FirstOrDefault()??"":selectedDay;
            if(next!=selectedDay||(!archive.ContainsKey(next+"R")&&fresh.ContainsKey(next+"R")))showQuant=!fresh.ContainsKey(next+"R");
            if(next!=selectedDay&&wideTab!="TrackTab")wideTab=wideDays.ContainsKey(next)?"WideTab":"";
            archive=fresh;selectedDay=next;DisplayDay();
        }catch{T("DailyHint").Text="日报目录读取失败，请检查访问权限。";}
    }
    void DisplayDay(){
        HintDaily();
        var days=V<StackPanel>("Days");days.Children.Clear();
        var body=V<StackPanel>("DailyBody");body.Children.Clear();
        V<ScrollViewer>("DailyScroll").ScrollToTop();
        foreach(var d in AllDates()){
            DailyReport editorial;archive.TryGetValue(d+"R",out editorial);
            var stack=new StackPanel();bool current=d==selectedDay;
            stack.Children.Add(Label(d.Replace("-","."),16,current?blue:ink,true));
            string desc=editorial==null?"仅量化快照":editorial.status=="selected"?editorial.candidates.Length+" 只观察股":editorial.status=="no_match"?"无匹配":"资料不足";
            if(editorial!=null&&editorial.origin=="待同步")desc+="   ·   待同步";
            else if(editorial!=null&&archive.ContainsKey(d+"Q"))desc+="   ·   有快照";
            if(wideDays.ContainsKey(d))desc="综合 3 只"+(editorial==null?"":" · 有日报");
            stack.Children.Add(Para(desc,12,muted,2));
            var b=ActionButton("",()=>{selectedDay=d;wideTab=wideDays.ContainsKey(d)?"WideTab":"";showQuant=!archive.ContainsKey(d+"R");DisplayDay();});
            b.HorizontalContentAlignment=HorizontalAlignment.Stretch;b.Padding=new Thickness(12,9,7,9);
            b.Background=current?Hex("#D9E7FF"):Brushes.Transparent;b.Margin=new Thickness(0,1,2,1);b.Content=stack;days.Children.Add(b);
        }
        T("DailyDate").Text=selectedDay==""?"收盘观察":selectedDay.Replace("-",".");
        B("Editorial").Background=showQuant?Brushes.Transparent:Hex("#DDE7FF");
        B("Numerical").Background=showQuant?Hex("#DDE7FF"):Brushes.Transparent;
        B("Editorial").Foreground=showQuant?muted:blue;B("Numerical").Foreground=showQuant?blue:muted;
        T("DailyFoot").Text="观察结果只供研究，不会改动自选股或触发模拟调仓。";
        if(ShowWide(body))return;
        DailyReport r;
        if(!archive.TryGetValue(selectedDay+(showQuant?"Q":"R"),out r)){
            var blank=new StackPanel();
            blank.Children.Add(Label(showQuant?"本日暂无量化快照":"等待观察日报",19,ink,true));
            blank.Children.Add(Para(showQuant?"量化快照使用收盘日线计算。未取得有效数据时，不生成当期快照。":
              "本地还没有这一天的看板日报。同步后将显示候选股、未来 1～2 周的催化事件、财报依据、反面证据与失效条件。",14,muted,12));
            if(!showQuant&&archive.ContainsKey(selectedDay+"Q")){
                var view=ActionButton("查看本日量化快照",()=>{showQuant=true;DisplayDay();});
                view.HorizontalAlignment=HorizontalAlignment.Left;view.Margin=new Thickness(0,16,0,0);view.Background=Brushes.White;view.Foreground=blue;blank.Children.Add(view);
            }
            body.Children.Add(Box(blank,"#B3E4EEFF",22));return;
        }
        string state=showQuant?"澄盘   /   收盘量化快照":r.origin=="待同步"?"本地研究   /   待同步至看板":"A 股观察   /   收盘研究";
        state+=r.status=="no_match"?"    ·    本日无匹配":r.status=="insufficient_data"?"    ·    资料不足":"    ·    "+r.candidates.Length+" 只";
        var summary=new StackPanel();summary.Children.Add(Label(state,13,blue,true));summary.Children.Add(Para(r.summary,14,ink,6));
        body.Children.Add(Box(summary,"#D9E7EFFF",15));
        if(r.candidates.Length==0)body.Children.Add(Para("本期未列入候选，不沿用上期名单。",14,muted,19));
        foreach(var pick in r.candidates){
            var block=new StackPanel();
            var header=new StackPanel{Orientation=Orientation.Horizontal};
            header.Children.Add(Label(pick.name,19,ink,true));
            var code=Label(pick.code,13,muted,true);code.Margin=new Thickness(12,3,0,0);header.Children.Add(code);block.Children.Add(header);
            Action<string,string,bool> section=(title,content,risk)=>{
                var h=Label(title,13,risk?Hex("#965622"):blue,true);h.Margin=new Thickness(0,12,0,1);
                block.Children.Add(h);block.Children.Add(Para(content,13.5,ink,1));
            };
            section(showQuant?"模型依据":"入选理由与收盘表现",pick.rationale,false);
            if(!showQuant){
                section("未来 1–2 周催化",pick.catalyst,false);
                section("财报与基本面",pick.quality,false);
            }
            section(showQuant?"波动与回撤":"反面证据",pick.counterEvidence,true);
            if(!showQuant){
                section("失效条件",pick.invalidation,true);
                block.Children.Add(new Border{Height=1,Background=Hex("#245F79AA"),Margin=new Thickness(0,14,0,6)});
                foreach(var source in pick.sources){
                    var link=ActionButton("",()=>{
                        try{if(Daily.Safe(source.url))Process.Start(new ProcessStartInfo(new Uri(source.url).AbsoluteUri){UseShellExecute=true});}
                        catch{MessageBox.Show(w,"系统无法打开该链接，请检查默认浏览器。","澄盘");}
                    });
                    link.ToolTip=source.url;link.HorizontalContentAlignment=HorizontalAlignment.Stretch;
                    link.Content=Para("↗  "+source.title,13,blue);link.Padding=new Thickness(1,5,2,5);block.Children.Add(link);
                }
            }
            var card=Box(block,"#C5FFFFFF",16);card.Margin=new Thickness(0,12,0,0);body.Children.Add(card);
        }
        T("DailyFoot").Text=(showQuant?"东方财富前复权日线   ·   量化快照未核验事件和财报":"收盘研究仅供观察   ·   原文链接由默认浏览器打开")+"   ·   不触发模拟调仓";
    }
    async Task DailyPreview(){
        try{
            OpenDaily();await Capture("daily");
            if(wideDays.Count>0){
                wideTab="BriefTab";DisplayDay();await Capture("brief");
                wideTab="TrackTab";DisplayDay();await Capture("track");
                w.Width=910;w.Height=608;wideTab="WideTab";DisplayDay();await Capture("narrow");
            }
            wideTab="";
            showQuant=true;DisplayDay();await Capture("quant");
            w.Width=910;w.Height=608;showQuant=false;DisplayDay();await Capture("compact");
            OpenPage(false);Render();T("State").Text="非交易时段    16:30:00";await Capture("header");
        }catch(Exception e){File.WriteAllText("observe-error.log",e.ToString());}
        w.Close();
    }
}
