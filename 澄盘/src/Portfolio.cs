using System;
using System.IO;
using System.Linq;
using System.Collections.Generic;
using System.Threading.Tasks;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Media;
using Microsoft.Win32;

partial class ChengPan {
    static int InitPaperOnly(){
        string root=AppDomain.CurrentDomain.BaseDirectory;
        string file=Path.Combine(root,"模拟组合.json");
        if(File.Exists(file))return 2;
        var json=new System.Web.Script.Serialization.JavaScriptSerializer();
        string settings=Path.Combine(root,"自选与设置.json");
        var user=File.Exists(settings)?json.Deserialize<Preferences>(File.ReadAllText(settings)):new Preferences();
        var b=new PaperBook{Enabled=true};
        if(PaperBook.Window(Market.Now)){
            var report=Ranking.Scan(Ranking.Pool(user.List.Keys),System.Threading.CancellationToken.None,(i,n)=>{});
            var quotes=Market.Quotes(report.Stocks.Take(5).Select(x=>x.Id).ToArray());
            b=b.Step(report,quotes,Market.Now);
        }
        using(var stream=new FileStream(file,FileMode.CreateNew,FileAccess.Write,FileShare.None))
        using(var output=new StreamWriter(stream))output.Write(json.Serialize(b));
        return 0;
    }
    bool bookOpen,runningBook,bookError;
    int bookTab,revision;
    PaperBook paper=new PaperBook();
    string ledger,statement,simStatus="尚未启动，可先查看调仓规则。",statementInfo="未连接华泰账户，请选择本地文件。";
    DateTime nextCheck,nextFile,fileTime;
    List<Holding> imported=new List<Holding>();
    void InitBooks(){
        ledger=Path.Combine(AppDomain.CurrentDomain.BaseDirectory,preview?"preview-ledger.json":"模拟组合.json");
        if(!preview)try{
            paper=PaperBook.Read(ledger);
            if(paper.Enabled)simStatus="已恢复模拟，等待检查。";
            else if(paper.Rounds>0)simStatus="模拟已暂停。";
        }catch{bookError=true;simStatus="模拟账本读取失败，已停止模拟并保留原文件。";}
        B("BookTab").Click+=(s,e)=>ShowBooks(bookTab);
        B("SimTab").Click+=(s,e)=>ShowBooks(0);
        B("LogTab").Click+=(s,e)=>ShowBooks(1);
        B("FileTab").Click+=(s,e)=>ShowBooks(2);
        B("BookRun").Click+=(s,e)=>{
            if(bookTab==2){
                var dialog=new OpenFileDialog{Filter="持仓文件 (*.csv;*.txt;*.tsv)|*.csv;*.txt;*.tsv",CheckFileExists=true,Multiselect=false};
                if(dialog.ShowDialog(w)==true){statement=dialog.FileName;imported.Clear();fileTime=DateTime.MinValue;ReadStatement();}
            }else TogglePaper();
        };
        B("BookAlt").Click+=(s,e)=>{
            if(bookTab!=2){CheckBook();return;}
            statement=null;imported.Clear();statementInfo="已断开文件，未更改原文件。";Books();
        };
    }
    void ShowBooks(int index){
        OpenPage(false);bookOpen=true;bookTab=index;
        V<Grid>("QuotesPage").Visibility=V<Grid>("QuoteFooter").Visibility=V<Border>("StatusBox").Visibility=Visibility.Collapsed;
        V<Grid>("BookPage").Visibility=T("BookFoot").Visibility=Visibility.Visible;
        B("QuotesTab").Background=Brushes.Transparent;B("QuotesTab").Foreground=muted;
        B("BookTab").Background=Brushes.White;B("BookTab").Foreground=blue;
        V<ScrollViewer>("BookScroll").ScrollToTop();Books();
    }
    void ReadStatement(){
        if(statement==null)return;
        try{
            var stamp=File.GetLastWriteTimeUtc(statement);
            var values=Statement.Read(statement);
            if(File.GetLastWriteTimeUtc(statement)!=stamp)throw new IOException();
            fileTime=stamp;imported=values;
            statementInfo="文件修改于 "+fileTime.ToLocalTime().ToString("yyyy-MM-dd HH:mm:ss")+"   ·   已读入 "+values.Count+" 只 A 股";
        }catch(Exception){
            statementInfo=imported.Count>0?"文件更新失败，以下为上次快照。请核对文件。":"读取失败，请检查编码、表头、重复代码和数值。";
        }
        if(bookOpen&&bookTab==2)Books();
    }
    void BookTick(){
        if(statement!=null&&Market.Now>=nextFile){
            nextFile=Market.Now.AddSeconds(5);
            try{if(File.GetLastWriteTimeUtc(statement)!=fileTime)ReadStatement();}catch{ReadStatement();}
        }
        if(paper.Enabled&&!bookError&&!runningBook&&Market.Now>=nextCheck)CheckBook();
    }
    void TogglePaper(){
        if(bookError)return;
        bool desired=!paper.Enabled;
        revision++;paper.Enabled=desired;
        try{paper.Save(ledger);}
        catch{paper.Enabled=false;bookError=true;simStatus="无法写入账本，本次运行已停止。";Books();return;}
        simStatus=desired?"自动模拟已开启。":"模拟已暂停，原有虚拟持仓保留。";
        Books();if(desired)CheckBook();
    }
    async void CheckBook(){await EvaluateBook();}
    async Task EvaluateBook(){
        if(bookTab==2&&bookOpen&&statement!=null)ReadStatement();
        if(!paper.Enabled||bookError||runningBook)return;
        nextCheck=Market.Now.AddSeconds(30);
        if(!PaperBook.Window(Market.Now)){
            simStatus="等待模拟时段，窗口关闭后不运行。";Books();return;
        }
        int serial=revision;
        runningBook=true;simStatus="正在检查排名与行情…";Books();
        try{
            var pool=Ranking.Pool(cfg.List.Keys);
            if(scanToken!=null)await activeScan;
            else if(report==null||report.Run.Date!=Market.Now.Date||!report.Requested.SequenceEqual(pool)||scanWarning!="")
                await RunScan();
            if(serial!=revision)return;
            var r=report;
            if(r==null||scanWarning!=""||!pool.SequenceEqual(r.Requested)||!pool.SequenceEqual(Ranking.Pool(cfg.List.Keys)))
                throw new InvalidOperationException("排名不可用，保留原模拟持仓。");
            var codes=r.Stocks.Take(5).Select(a=>a.Id).Concat(paper.Lots.Select(l=>l.Id)).Distinct().ToArray();
            var prices=await Task.Run(()=>Market.Quotes(codes));
            if(serial!=revision||!paper.Enabled||!pool.SequenceEqual(Ranking.Pool(cfg.List.Keys)))return;
            var changed=paper.Step(r,prices,Market.Now);
            if(changed.Rounds!=paper.Rounds){
                changed.Save(ledger);
                simStatus="第 "+changed.Rounds+" 期已完成，仅记入模拟账本。";
            }else simStatus="本期未到调仓日，仅更新模拟估值。";
            paper=changed;
            nextCheck=Market.Now.AddMinutes(1);
        }catch(Exception ex){
            if(serial==revision){
                simStatus=ex is InvalidOperationException?ex.Message:"数据或账本不可用，本次未记账。";
                nextCheck=Market.Now.AddMinutes(3);
            }
        }finally{runningBook=false;Books();}
    }
    static string CashText(decimal val){return val.ToString("N2");}
    static Grid LineOfText(string[] cells,bool header){
        var g=new Grid{Height=header?30:48,Margin=new Thickness(6,0,6,0)};
        for(int i=0;i<cells.Length;i++){
            g.ColumnDefinitions.Add(new ColumnDefinition{Width=new GridLength(new[]{1.45,.85,1,1,1.25}[i],GridUnitType.Star)});
            var label=Label(cells[i],header?12:13,header?muted:ink,!header);
            label.TextWrapping=TextWrapping.NoWrap;label.ToolTip=cells[i];
            if(i>0)label.TextAlignment=TextAlignment.Right;
            if(!header&&i==4)label.Foreground=cells[i].StartsWith("-")?fall:cells[i].StartsWith("+")?rise:muted;
            Grid.SetColumn(label,i);g.Children.Add(label);
        }
        return g;
    }
    void Books(){
        if(!bookOpen)return;
        bool file=bookTab==2;
        string[] tabs={"SimTab","LogTab","FileTab"};
        for(int i=0;i<3;i++){
            B(tabs[i]).Background=i==bookTab?Hex("#DDE8FF"):Brushes.Transparent;
            B(tabs[i]).Foreground=i==bookTab?blue:muted;
        }
        T("BookTitle").Text=file?"华泰持仓   ·   文件快照":"AI 定期调仓   ·   "+(paper.Enabled?"模拟运行中":"模拟未运行");
        T("BookNote").Text=file?statementInfo:simStatus;
        T("BookNote").ToolTip=T("BookNote").Text;
        B("BookRun").Content=file?"选择持仓文件":paper.Enabled?"暂停自动模拟":"启动自动模拟";
        B("BookRun").IsEnabled=file||!bookError;
        B("BookAlt").Content=file?"断开文件":"立即检查";
        B("BookAlt").Visibility=Show(file?statement!=null:paper.Enabled&&!runningBook);
        T("BookFoot").Text=file?"仅在本机读取所选文件，价格以文件为准。未登录券商，不上传文件或持仓信息。":
            "仅模拟  ·  未连接券商，无法下单。"+(paper.LastMark==""?"":"   最近估值 "+paper.LastMark)+"   模拟未计交易费用、滑点及成交限制。";
        var lots=file?imported:paper.Lots;
        var summary=V<System.Windows.Controls.Primitives.UniformGrid>("Summary");summary.Children.Clear();
        var stats=file?new[]{"持仓市值","持仓成本","估算浮盈亏","持仓数量"}:new[]{"模拟总资产","模拟可用现金","累计模拟盈亏","已调仓"};
        var values=file?new[]{CashText(lots.Sum(l=>l.Value)),CashText(lots.Sum(l=>l.Units*l.Cost)),CashText(lots.Sum(l=>l.Gain)),lots.Count+" 只"}:
            new[]{CashText(paper.Total()),CashText(paper.Cash),CashText(paper.Total()-100000m),paper.Rounds+" 期"};
        for(int i=0;i<4;i++){
            var p=new StackPanel();p.Children.Add(Label(stats[i],12,muted));
            var val=Label(file&&lots.Count==0?"—":values[i],19,ink,true);val.Margin=new Thickness(0,5,0,0);
            val.ToolTip=val.Text;p.Children.Add(val);summary.Children.Add(p);
        }
        var rows=V<StackPanel>("BookRows");rows.Children.Clear();
        if(bookTab==1){
            if(paper.Records.Count==0)rows.Children.Add(Para("暂无模拟记录。首次调仓后，这里会列出每笔模拟买卖。",14,muted,15));
            foreach(var line in paper.Records)rows.Children.Add(Para(line,13,line.Contains("期")?blue:ink,line.Contains("期")?13:7));
        }else{
            rows.Children.Add(LineOfText(new[]{"证券","股数","成本价",file?"文件价":"模拟现价","浮盈亏"},true));
            if(lots.Count==0){
                var card=new StackPanel();
                card.Children.Add(Label(file?"选择本地 A 股持仓文件":"等候首次模拟建仓",18,ink,true));
                card.Children.Add(Para(file?"支持 CSV 或制表符分隔的 TXT、TSV。选中后自动跟随这份文件的更新。":
                    "启动后，澄盘会在模拟时段检查 AI 排名，用虚拟资金记录买卖。可随时暂停。",13,muted,10));
                var box=Box(card,"#83E2ECFF",21);box.Margin=new Thickness(4,24,4,0);rows.Children.Add(box);
            }
            foreach(var item in lots){
                var row=LineOfText(new[]{item.Name+"\n"+item.Id.Substring(2),item.Units.ToString("N0"),item.Cost.ToString("0.00##"),item.Mark.ToString("0.00##"),item.Gain.ToString("+0.00;-0.00;0.00")},false);
                rows.Children.Add(row);rows.Children.Add(new Border{Height=1,Background=Hex("#14384D73")});
            }
        }
        var side=V<StackPanel>("Rules");side.Children.Clear();
        side.Children.Add(Label(file?"本地读取说明":"调仓规则",17,ink,true));
        Action<string,string> block=(title,description)=>{
            var t=Label(title,13,blue,true);t.Margin=new Thickness(0,14,0,0);side.Children.Add(t);
            side.Children.Add(Para(description,12.5,muted,4));
        };
        if(file){
            block("文件格式","证券代码、证券名称、持仓数量、成本价、最新价。请保留六位代码。");
            block("更新方式","每 5 秒检查文件修改时间。重新导出并覆盖原文件后更新。退出即断开。");
            block("与模拟隔离","不读取交易密码，不把文件持仓加入 AI 股票池或模拟账户。");
        }else{
            block("10 万元虚拟资金","从 AI 总榜取前 5 名，目标各占 20%，按 100 股向下取整，余款留作现金。");
            block("每 5 个交易日","按排名日线计数，到期先计算持仓差额，再按最新价模拟买卖。");
            block("北京时间","09:35–11:30、13:05–14:55。仅在程序运行时检查。过期报价不成交。");
            if(paper.Rounds>0)block("上次模拟调仓",paper.Executed+"   ·   依据 "+paper.SignalDay+" 排名");
        }
    }
    async Task BooksPreview(){
        try{
            ShowBooks(0);await Capture("start");
            imported=Statement.Parse("证券代码,证券名称,持仓数量,成本价,最新价\n000001,示例甲,200,12,11.75\n600519,示例乙,100,1390.85,1420.8");
            statementInfo="演示数据  ·  非真实账户";ShowBooks(2);await Capture("statement");
            ShowBooks(0);paper.Enabled=true;await EvaluateBook();
            if(paper.Rounds==0)throw new Exception(simStatus);
            await Capture("paper");ShowBooks(1);await Capture("entries");
            w.Width=910;w.Height=608;ShowBooks(0);await Capture("compact");
            OpenPage(false);Render();await Capture("return");
        }catch(Exception ex){File.WriteAllText("paper-error.log",ex.ToString());}
        w.Close();
    }
}
