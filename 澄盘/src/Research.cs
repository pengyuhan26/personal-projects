using System;
using System.Collections.Generic;
using System.Linq;
using System.IO;
using System.Threading;
using System.Threading.Tasks;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Media;
using System.Windows.Shapes;

partial class ChengPan {
    bool research;
    int filter;
    ScreenResult report;
    CancellationTokenSource scanToken;
    Candidate focus;
    Task activeScan;
    string scanWarning="";
    void InitResearch(){
        B("QuotesTab").Click+=(s,e)=>OpenPage(false);
        B("ScreenTab").Click+=(s,e)=>OpenPage(true);
        B("Scan").Click+=(s,e)=>{if(scanToken==null)StartScan();else scanToken.Cancel();};
        B("Review").Click+=(s,e)=>Audit();
        B("AuditClose").Click+=(s,e)=>V<Grid>("Audit").Visibility=Visibility.Collapsed;
        V<Grid>("Audit").MouseDown+=(s,e)=>{if(e.OriginalSource==s)V<Grid>("Audit").Visibility=Visibility.Collapsed;};
        T("ResearchFoot").Text="本地岭回归   ·   排名仅用于比较样本，历史表现不代表未来收益。";
    }
    void OpenPage(bool show){
        dailyOpen=false;V<Grid>("DailyPage").Visibility=T("DailyFoot").Visibility=Visibility.Collapsed;
        B("DailyTab").Background=Brushes.Transparent;B("DailyTab").Foreground=muted;
        bookOpen=false;V<Grid>("BookPage").Visibility=T("BookFoot").Visibility=Visibility.Collapsed;
        B("BookTab").Background=Brushes.Transparent;B("BookTab").Foreground=muted;
        research=show;
        V<Grid>("QuotesPage").Visibility=V<Grid>("QuoteFooter").Visibility=Show(!show);
        V<Grid>("Research").Visibility=T("ResearchFoot").Visibility=Show(show);
        V<Border>("StatusBox").Visibility=Show(!show&&!cfg.Mini);
        B("QuotesTab").Background=show?Brushes.Transparent:Brushes.White;
        B("ScreenTab").Background=show?Brushes.White:Brushes.Transparent;
        B("QuotesTab").Foreground=show?muted:blue;B("ScreenTab").Foreground=show?blue:muted;
        if(!show||scanToken!=null)return;
        if(report==null||!Ranking.Pool(cfg.List.Keys).SequenceEqual(report.Requested)||report.Run.Date!=Market.Now.Date||
            (report.Run.Hour<16&&Market.Now.Hour>=16))StartScan();
        else ShowReport();
    }
    void StartScan(){activeScan=RunScan();}
    async Task RunScan(){
        if(scanToken!=null)return;
        scanToken=new CancellationTokenSource();
        var cancel=scanToken;var token=cancel.Token;
        var ids=Ranking.Pool(cfg.List.Keys);
        scanWarning="";
        T("ScanTitle").Text="AI 选股";
        T("ScanNote").Text="60 只预设 A 股与我的自选，去重后共 "+ids.Length+" 只";
        B("Review").Visibility=Visibility.Collapsed;B("Scan").Content="取消分析";
        V<Grid>("Results").Visibility=Visibility.Collapsed;
        V<Border>("WorkBox").Visibility=Visibility.Visible;
        T("WorkTitle").Text="正在核对报价和交易日期";
        T("WorkHint").Text="使用最近 201 个完整交易日训练模型，首次读取约需数十秒";
        var progress=V<ProgressBar>("Progress");progress.Maximum=ids.Length;progress.Value=0;progress.Visibility=Visibility.Visible;
        try{
            if(offline)throw new InvalidOperationException("网络不可用，请联网后重试。");
            var result=await Task.Run(()=>Ranking.Scan(ids,token,(n,total)=>{
                w.Dispatcher.BeginInvoke(new Action(()=>{
                    if(scanToken!=cancel)return;
                    progress.Value=n;T("WorkTitle").Text=n==total?"正在逐期检验模型":"正在读取日线    "+n+" / "+total;
                }));
            },preview),token);
            token.ThrowIfCancellationRequested();
            report=result;focus=null;
        }catch(OperationCanceledException){scanWarning="已取消本次分析";}
        catch(InvalidOperationException ex){scanWarning=ex.Message;}
        catch(Exception){scanWarning="无法完成分析，请检查网络或稍后重试。";}
        finally{cancel.Dispose();scanToken=null;}
        B("Scan").Content="重新分析";
        if(report!=null){ShowReport();return;}
        progress.Visibility=Visibility.Collapsed;
        T("WorkTitle").Text=scanWarning;T("WorkHint").Text="没有生成排名，可点击右上角重新分析";
    }
    void ShowReport(){
        V<Grid>("Results").Visibility=Visibility.Visible;
        V<Border>("WorkBox").Visibility=Visibility.Collapsed;B("Review").Visibility=Visibility.Visible;
        T("ScanTitle").Text="AI 选股   ·   日线截至 "+report.Date.ToString("yyyy.MM.dd");
        T("ScanNote").Text=scanWarning!=""?"上次结果  ·  "+scanWarning:
            report.Stocks.Count+" / "+report.Requested.Length+" 只参与排名   ·   模型按未来 5 个交易日的预估相对表现排序";
        T("ScanNote").Foreground=scanWarning==""?muted:Hex("#A05019");
        T("ResearchFoot").Text="东方财富日线   ·   60 只预设股与自选股   ·   "+report.Run.ToString("MM-dd HH:mm")+" 分析   ·   排名仅供研究，历史表现不代表未来收益。";
        FillRanks(true);
    }
    static string Pct(double r){return Signed(r*100)+"%";}
    static string Plain(double r){return (r*100).ToString("0.00")+"%";}
    static TextBlock Para(string text,double size,Brush color,int top=0){
        var t=Label(text,size,color);t.TextWrapping=TextWrapping.Wrap;t.TextTrimming=TextTrimming.None;t.LineHeight=size*1.52;
        t.Margin=new Thickness(0,top,0,0);return t;
    }
    static Border Box(UIElement child,string color,int pad=10){
        return new Border{Background=Hex(color),CornerRadius=new CornerRadius(12),Padding=new Thickness(pad),Child=child};
    }
    void FillRanks(bool reset){
        var tabs=V<StackPanel>("Filters");tabs.Children.Clear();
        var titles=new[]{"全部","仅自选","低波动","双周期上涨"};
        foreach(int i in Enumerable.Range(0,titles.Length)){
            var b=ActionButton(titles[i],()=>{filter=i;FillRanks(true);});
            b.Margin=new Thickness(0,0,4,0);b.Padding=new Thickness(11,6,11,6);
            b.Background=filter==i?blue:Hex("#93E2EAF9");b.Foreground=filter==i?Brushes.White:ink;
            b.ToolTip=new[]{"60 只预设股与自选股的并集","只看已加入自选的股票","20 日日收益波动率不高于样本中位数","5 日、20 日涨跌幅都大于零"}[i];
            tabs.Children.Add(b);
        }
        var stocks=report.Stocks.Where(s=>filter==0||filter==1&&cfg.List.ContainsKey(s.Id)||
            filter==2&&s.Features[4]<=report.MedianVol||filter==3&&s.Features[1]>0&&s.Features[2]>0).ToList();
        if(!stocks.Contains(focus))focus=stocks.FirstOrDefault();
        var rows=V<StackPanel>("RankRows");rows.Children.Clear();
        if(reset)V<ScrollViewer>("StockScroll").ScrollToTop();
        if(stocks.Count==0)rows.Children.Add(Para("当前筛选没有结果，可切换到「全部」。",13,muted,14));
        foreach(var stock in stocks){
            var grid=new Grid{Height=53};
            var num=Label(stock.Rank.ToString("00"),14,stock.Rank<=5?blue:muted,true);grid.Children.Add(num);
            var names=new StackPanel{VerticalAlignment=VerticalAlignment.Center,Margin=new Thickness(39,0,164,0)};
            names.Children.Add(Label(stock.Name,14,ink,true));
            names.Children.Add(Label(stock.Id.Substring(2)+(cfg.List.ContainsKey(stock.Id)?"   自选":""),11.5,muted));
            grid.Children.Add(names);
            for(int j=1;j<=2;j++){
                double r=stock.Features[j];
                var change=Label(Pct(r),14,ColorFor(r),true);change.HorizontalAlignment=HorizontalAlignment.Right;
                change.Margin=new Thickness(0,0,j==1?90:0,0);grid.Children.Add(change);
            }
            var button=ActionButton("",()=>{focus=stock;FillRanks(false);});
            button.Content=grid;button.HorizontalContentAlignment=HorizontalAlignment.Stretch;
            button.Padding=new Thickness(11,0,12,0);button.Margin=new Thickness(0,1,3,1);
            if(focus==stock)button.Background=Hex("#D9E7FF");
            rows.Children.Add(button);
        }
        Profile();
    }
    void OpenStock(Candidate s){
        if(!cfg.List.ContainsKey(s.Id)&&cfg.List.Count>=60){MessageBox.Show(w,"自选已满，请先移除一只股票。","澄盘");return;}
        OpenPage(false);Choose(new KeyValuePair<string,string>(s.Id,s.Name));
    }
    void Profile(){
        V<ScrollViewer>("ProfileScroll").ScrollToTop();
        var pane=V<StackPanel>("Profile");pane.Children.Clear();
        var s=focus;
        if(s==null){pane.Children.Add(Para("历史检验中可查看未参与排名的股票和原因。",14,muted,20));return;}
        var top=new Grid();
        var head=new StackPanel{Margin=new Thickness(0,0,115,0)};
        head.Children.Add(Label(s.Name,21,ink,true));
        head.Children.Add(Label(Market.Exchange(s.Id)+"  "+s.Id.Substring(2)+"     ·     样本排名 "+s.Rank+" / "+report.Stocks.Count,12,muted));
        top.Children.Add(head);
        bool saved=cfg.List.ContainsKey(s.Id);
        var add=ActionButton(saved?"查看行情":"＋ 加入自选",()=>OpenStock(s));
        add.Background=Hex("#E0E9FF");add.Foreground=blue;add.HorizontalAlignment=HorizontalAlignment.Right;
        add.VerticalAlignment=VerticalAlignment.Center;add.Padding=new Thickness(12,8,12,8);top.Children.Add(add);
        pane.Children.Add(top);
        var chartBox=new StackPanel();
        var header=new Grid();
        header.Children.Add(Label("近 60 日  ·  前复权收盘",12,muted));
        var value=Label(Price(s.Prices.Last())+"    "+Pct(s.Features[3]),14,ink,true);
        value.HorizontalAlignment=HorizontalAlignment.Right;header.Children.Add(value);chartBox.Children.Add(header);
        var points=s.Prices.Skip(s.Prices.Length-61).ToArray();double low=points.Min(),span=Math.Max(.001,points.Max()-low);
        var graph=new Canvas{Width=400,Height=63};var line=new Polyline{Stroke=blue,StrokeThickness=2.2,StrokeLineJoin=PenLineJoin.Round};
        var area=new Polygon{Fill=new LinearGradientBrush(Color.FromArgb(65,66,110,240),Color.FromArgb(2,66,110,240),90)};
        for(int i=0;i<points.Length;i++){
            var pt=new Point(i*400.0/60,59-54*(points[i]-low)/span);line.Points.Add(pt);area.Points.Add(pt);
        }
        area.Points.Add(new Point(400,63));area.Points.Add(new Point(0,63));
        graph.Children.Add(area);graph.Children.Add(line);
        chartBox.Children.Add(new Viewbox{Child=graph,Height=63,Stretch=Stretch.Fill,Margin=new Thickness(0,6,0,0)});
        var frame=Box(chartBox,"#91E6EEFF",12);frame.Margin=new Thickness(0,13,0,13);pane.Children.Add(frame);
        var stats=new System.Windows.Controls.Primitives.UniformGrid{Columns=3,Rows=1};
        foreach(int i in new[]{2,4,5}){
            var item=new StackPanel();item.Children.Add(Label(i==2?"20 日涨跌":i==4?"日波动率":"最大回撤",12,muted));
            item.Children.Add(Label(i==2?Pct(s.Features[i]):Plain(s.Features[i]),17,i==2?ColorFor(s.Features[i]):ink,true));stats.Children.Add(item);
        }
        stats.ToolTip="三项均使用最近 20 个交易日，波动率未年化。";pane.Children.Add(stats);
        pane.Children.Add(new Border{Height=1,Background=Hex("#2040578E"),Margin=new Thickness(0,13,0,10)});
        pane.Children.Add(Label("哪些因素影响了排名？",15,ink,true));
        var terms=Enumerable.Range(0,s.Contributions.Length).OrderByDescending(i=>Math.Abs(s.Contributions[i])).ToArray();
        foreach(int i in terms.Take(2)){
            var bar=new Grid{Margin=new Thickness(0,6,0,0)};
            bool pos=s.Contributions[i]>0;
            bar.Children.Add(Label(Ranking.Factors[i]+"    "+(i==4||i==7?Plain(s.Features[i]):Pct(s.Features[i])),13,ink));
            var effect=Label(s.Contributions[i]==0?"中性":pos?"拉高排名":"拉低排名",12,pos?blue:muted,true);
            effect.HorizontalAlignment=HorizontalAlignment.Right;bar.Children.Add(effect);
            bar.ToolTip="对模型相对得分的贡献 "+(s.Contributions[i]*100).ToString("+0.000;-0.000;0.000")+" 个百分点";
            pane.Children.Add(bar);
        }
        string risk="20 日波动"+(s.Features[4]>report.MedianVol?"高于":"不高于")+"样本中位数 "+Plain(report.MedianVol)+"。";
        if(s.Features[5]<-.1)risk+="期间最大回撤超过 10%。";
        else if(s.Features[1]*s.Features[2]<0)risk+="5 日和 20 日走势方向相反。";
        else risk+="短期走势可能反转。";
        pane.Children.Add(Para(risk,12.5,muted,10));
        var checks=report.Checks;int wins=checks.Count(a=>a.Excess>0);
        var bt=ActionButton("历史检验  ·  前五名组合有 "+wins+" / "+checks.Count+" 期跑赢样本均值   ›",()=>Audit());
        bt.Margin=new Thickness(0,11,0,0);bt.Background=Hex("#C8E5ECFA");bt.Foreground=blue;bt.Padding=new Thickness(5,8,5,8);
        pane.Children.Add(bt);
    }
    void Audit(){
        if(report==null)return;
        var items=V<StackPanel>("AuditText");items.Children.Clear();
        var periods=report.Checks;
        items.Children.Add(Para("前五名组合平均每期相对样本均值 "+Signed(periods.Average(a=>a.Excess)*100)+" 个百分点",16,ink));
        items.Children.Add(Para("每期 5 个交易日。按当时可见的价格拟合岭回归，先排名，再比较下一期前五名等权平均涨跌与全样本等权平均涨跌。筛选按钮不改变检验结果。",12.5,muted,6));
        Action<string[],bool> row=(parts,heading)=>{
            var g=new Grid{Height=22};
            for(int i=0;i<4;i++){
                var label=Label(parts[i],12.5,heading?blue:ink,heading);
                label.Margin=new Thickness(new[]{0,220,340,455}[i],0,0,0);g.Children.Add(label);
            }
            items.Children.Add(g);
        };
        items.Children.Add(new Border{Height=8});
        row(new[]{"检验区间","前五名","样本均值","差值 (百分点)"},true);
        foreach(var p in periods.AsEnumerable().Reverse())row(new[]{p.From+"  至  "+p.To.Substring(5),Pct(p.Leaders),Pct(p.Pool),Signed(100*p.Excess)},false);
        items.Children.Add(Para("局限  ·  按当前样本回看，存在选样和幸存者偏差。未计费用、滑点或涨跌停成交限制，按收盘价计算，不能视为实盘收益或个股上涨概率。",12.5,Hex("#925421"),9));
        items.Children.Add(Para("模型与数据",15,ink,12));
        items.Children.Add(Para("东方财富前复权日线，最近 201 个对齐交易日。"+report.Samples+" 条训练样本，学习未来 5 日相对股票池平均涨跌幅。按日期做标准化，展示绝对贡献最大的两项。正负方向随训练变化。",13,muted,5));
        items.Children.Add(Para("特征  ·  "+string.Join("、",Ranking.Factors)+"。",13,muted,6));
        items.Children.Add(Para("已排除 "+report.Skipped.Count+" 只",15,ink,12));
        foreach(var p in report.Skipped.OrderBy(x=>x.Key))items.Children.Add(Para(p.Key.Substring(2)+"   "+p.Value,13,muted,4));
        V<Grid>("Audit").Visibility=Visibility.Visible;V<ScrollViewer>("AuditScroll").ScrollToTop();
    }
    async Task ResearchPreview(){
        try{
            OpenPage(true);await activeScan;
            if(offline){
                if(report!=null||scanWarning=="")throw new Exception("offline state");
                await Capture("no-network");
            }else{
                if(report==null)throw new Exception(scanWarning);
                await Capture("ranking");Audit();await Capture("checks");V<Grid>("Audit").Visibility=Visibility.Collapsed;
                w.Width=910;w.Height=608;filter=1;FillRanks(true);await Capture("watch");
                for(int i=2;i<=3;i++){filter=i;FillRanks(true);}
                var extra=report.Stocks.First(s=>!cfg.List.ContainsKey(s.Id));OpenStock(extra);
                while(busy)await Task.Delay(100);
                if(selected!=extra.Id||research||!cfg.List.ContainsKey(extra.Id))throw new Exception("add");
                await Capture("added");
                OpenPage(true);if(scanToken!=null)throw new Exception("unwanted rebuild");
                cfg.Mini=true;Mode();await Capture("floating");
                var log="Samples "+report.Samples+" Tests "+report.Checks.Count+" Date "+report.Date.ToString("yyyy-MM-dd")+" Skipped "+report.Skipped.Count;
                File.WriteAllText("rank-test.txt",log);
            }
        }catch(Exception e){File.WriteAllText("research-error.log",e.ToString());}
        w.Close();
    }
}
