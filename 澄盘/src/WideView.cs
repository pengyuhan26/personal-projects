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
    string wideTab="",wideMessage="",seriesKey="W";
    bool wideRunning;
    DateTime wideCheck;
    Dictionary<string,WideDay> wideDays=new Dictionary<string,WideDay>();
    IEnumerable<string> AllDates(){return archive.Values.Select(v=>v.tradeDate).Concat(wideDays.Keys).Distinct().OrderByDescending(x=>x);}
    void ReloadWide(){
        ReadDaily(true);
        if(!offline&&!preview&&!wideRunning)RunWide();
    }
    async void RunWide(){
        if(wideRunning)return;
        wideRunning=true;
        try{
            await Task.Run(()=>EndOfDay.Update(msg=>w.Dispatcher.BeginInvoke(new Action(()=>{
                wideMessage=msg.Length>65?msg.Substring(0,64)+"…":msg;
                if(dailyOpen)HintDaily();
            }))));
        }catch{wideMessage="未完成更新，保留上次记录。";}
        finally{wideCheck=Market.Now.AddMinutes(30);wideRunning=false;}
        if(dailyOpen)ReadDaily(true);
    }
    static Border PanelBox(StackPanel contents,string color="#C9FFFFFF"){
        var panel=Box(contents,color,14);panel.Margin=new Thickness(0,0,0,11);return panel;
    }
    static void SmallTitle(StackPanel panel,string title){
        var caption=Label(title,14,blue,true);caption.Margin=new Thickness(0,10,0,1);panel.Children.Add(caption);
    }
    static void Metric(System.Windows.Controls.Primitives.UniformGrid grid,string key,string value,Brush brush){
        var p=new StackPanel();p.Children.Add(Label(key,12,muted));
        var n=Label(value,16,brush,true);n.Margin=new Thickness(0,3,0,0);p.Children.Add(n);grid.Children.Add(p);
    }
    void NewsLink(StackPanel panel,Brief news){
        if(news==null||string.IsNullOrWhiteSpace(news.title))return;
        Uri u;
        bool safe=Uri.TryCreate(news.link,UriKind.Absolute,out u)&&u.Scheme=="https"&&u.UserInfo==""&&u.IsDefaultPort&&
             (Daily.Safe(news.link)||u.IdnHost=="finance.eastmoney.com"||u.IdnHost=="data.eastmoney.com");
        panel.Children.Add(Para(news.note+"    "+news.day,12,muted,8));
        if(!safe){panel.Children.Add(Para(news.title,13.5,ink));return;}
        var b=ActionButton("",()=>{try{Process.Start(new ProcessStartInfo(u.AbsoluteUri){UseShellExecute=true});}catch{MessageBox.Show(w,"链接打开失败。","澄盘");}});
        b.HorizontalContentAlignment=HorizontalAlignment.Stretch;b.Padding=new Thickness(0,2,0,4);
        b.Content=Para(news.title+"  ↗",13.5,blue);b.ToolTip=u.AbsoluteUri;panel.Children.Add(b);
        string clue=Implication(news.title);
        if(clue!="")panel.Children.Add(Para(clue,12,muted,1));
    }
    static string Implication(string title){
        Func<string,bool> has=pattern=>System.Text.RegularExpressions.Regex.IsMatch(title,pattern);
        if(has("防洪|水利|流域"))return "水利建设规划要转成订单，还需核对预算、招标与施工周期。";
        if(has("事故|隐患|安全生产"))return "安全标准变化可能增加合规支出。关注生效日、适用行业和设备更新要求。";
        if(has("回购"))return "区分回购预案、授信和实际成交，跟踪执行比例及现金流压力。";
        if(has("减持|质押|诉讼|处罚"))return "核对涉及的股数、金额和实际执行情况，评估供给或现金流风险。";
        if(has("基础教育|教育改革"))return "关注财政投入、采购范围和落地节奏，不能从文件标题推断公司收入。";
        if(has("算力|人工智能|芯片"))return "关注实际资本开支和新增订单，同时核对设备折旧与毛利率。";
        if(has("中标|签订合同"))return "对比合同额与年收入，核实履约条件、回款进度及收入确认时点。";
        if(has("借款|贷款|降息|融资"))return "融资条件变化可能影响财务费用，需核对期限、利率和到期偿债安排。";
        if(has("受理|临床"))return "受理或临床进展距离商业化仍有审批和销售风险。";
        return "";
    }
    bool ShowWide(StackPanel body){
        foreach(string k in new[]{"WideTab","BriefTab","TrackTab","Editorial","Numerical"}){
            bool on=k==(wideTab!=""?wideTab:showQuant?"Numerical":"Editorial");
            B(k).Foreground=on?blue:muted;B(k).Background=on?Hex("#DDE7FF"):Brushes.Transparent;
        }
        if(wideTab=="")return false;
        if(wideTab=="TrackTab"){
            try{TrackPanel(body);}catch{body.Children.Add(Para("跟踪文件暂时不可读，请刷新收盘数据。",14,muted,12));}
            return true;
        }
        WideDay day;
        if(!wideDays.TryGetValue(selectedDay,out day)){
            body.Children.Add(Para("这一天尚无综合榜。收盘后可点击左下方刷新，历史榜单不会用今天的数据回填。",14,muted,10));
            return true;
        }
        var top=new StackPanel();
        if(wideTab=="BriefTab"){
            top.Children.Add(Label("财经快讯与政策线索",17,ink,true));
            top.Children.Add(Para("按标题关键词归类 "+day.newsCount+" 条当日快讯，列出主要主题和近 30 日政策。点击标题查看原文。政策影响及公司关联请对照观察日报。",13,muted,6));
            body.Children.Add(PanelBox(top,"#D9E7EFFF"));
            foreach(bool gov in new[]{true,false}){
                var block=new StackPanel();block.Children.Add(Label(gov?"中国政府网  ·  最新政策":"东方财富  ·  收盘快讯",15,ink,true));
                foreach(var n in day.context.Where(b=>b.note.StartsWith("政策")==gov))NewsLink(block,n);
                if(block.Children.Count==1)block.Children.Add(Para("暂无可用条目",13,muted,8));
                body.Children.Add(PanelBox(block));
            }
            foreach(var p in day.picks){
                var block=new StackPanel();block.Children.Add(Label(p.name+"  ·  公告",15,ink,true));
                foreach(var n in p.events)NewsLink(block,n);
                if(p.events.Count==0)block.Children.Add(Para("近 30 日未取到符合时间条件的公告。",13,muted,8));
                body.Children.Add(PanelBox(block));
            }
            T("DailyFoot").Text="快讯和公告截取至 16:30，政策按发布日筛选。主题归类不代表利好或利空。";
        }else{
            var stats=new System.Windows.Controls.Primitives.UniformGrid{Rows=1,Columns=4};
            Metric(stats,"沪深清单",day.total.ToString("N0"),ink);Metric(stats,"财报匹配",day.matched.ToString("N0"),ink);
            Metric(stats,"通过初筛",day.eligible.ToString("N0"),ink);Metric(stats,"模型复核",day.aligned+" / 40",blue);
            top.Children.Add(stats);
            top.Children.Add(Para("有效行情 "+day.valid.ToString("N0")+" 只    ·    榜单生成于 "+day.created+"    ·    "+day.source,12,muted,7));
            body.Children.Add(PanelBox(top,"#D9E7EFFF"));
            int rank=0;
            foreach(var p in day.picks){
                var card=new StackPanel();var row=new Grid();
                var name=Label((++rank).ToString("00")+"    "+p.name+"   "+p.code,17,ink,true);
                name.Margin=new Thickness(0,0,105,0);row.Children.Add(name);
                var score=Label(p.score.ToString("0.0")+" 分",18,blue,true);score.HorizontalAlignment=HorizontalAlignment.Right;row.Children.Add(score);card.Children.Add(row);
                card.Children.Add(Para("基本面 "+p.quality.ToString("0.0")+" / 40      量价 "+p.active.ToString("0.0")+" / 20      趋势 "+p.trend.ToString("0.0")+" / 15      模型 "+p.model.ToString("0.0")+" / 25",12.5,blue,6));
                var bar=new ProgressBar{Height=4,Maximum=100,Value=p.score,Foreground=Hex("#567DFA"),Background=Hex("#E0E7F7"),BorderThickness=new Thickness(0),Margin=new Thickness(0,8,0,4)};
                card.Children.Add(bar);
                SmallTitle(card,"量价与走势");
                card.Children.Add(Para("收盘 "+Price(p.price)+" 元，成交 "+(p.volume/10000).ToString("0.00")+" 万手，换手 "+p.turn.ToString("0.00")+"%，量比 "+p.ratio.ToString("0.00")+"。近 5 日 "+Signed(p.five)+"%，近 60 日 "+Signed(p.sixty)+"%，偏离 20 日线 "+Pct(p.ma)+"。",13.5,ink));
                SmallTitle(card,p.period+" 财报  ·  "+p.published+" 披露");
                card.Children.Add(Para("营收 "+(p.income/1e8).ToString("0.00")+" 亿，同比 "+Signed(p.revenue)+"%。归母净利润 "+(p.earnings/1e8).ToString("0.00")+" 亿，同比 "+Signed(p.profit)+"%。加权 ROE "+p.roe.ToString("0.00")+"%，每股经营现金流 "+p.cash.ToString("0.00")+" 元。",13.5,ink));
                var risk=p.cash<=0?"经营现金流非正。":p.profit<0?"归母净利润同比下降。":p.profit<p.revenue?"利润增速低于营收增速。":"需核实增长能否持续。";
                card.Children.Add(Para("风险  ·  "+risk+"近 20 日最大回撤 "+Plain(p.draw)+"。",13,Hex("#965622"),9));
                body.Children.Add(PanelBox(card));
            }
            body.Children.Add(Para("先按财务质量、交易活跃度和趋势初筛，前 40 名用 201 根日线复核。分数反映相对排序，不能解释为胜率。新闻与政策单独核验，不做关键词加分。",13,muted));
            T("DailyFoot").Text="行情、财报来自腾讯或东方财富。仅作研究，不改变模拟调仓。";
        }
        foreach(var msg in day.warnings)body.Children.Add(Para(msg,12,muted,6));
        return true;
    }
    static Grid TableLine(string[] cells,bool heading){
        var grid=new Grid{Height=heading?30:39};
        for(int i=0;i<cells.Length;i++){
            grid.ColumnDefinitions.Add(new ColumnDefinition{Width=new GridLength(i==0?1.32:1,GridUnitType.Star)});
            var l=Label(cells[i],heading?12:13,heading?muted:ink,!heading);l.ToolTip=cells[i];
            l.TextAlignment=i==0?TextAlignment.Left:TextAlignment.Right;
            Grid.SetColumn(l,i);grid.Children.Add(l);
        }
        return grid;
    }
    void TrackPanel(StackPanel body){
        T("DailyDate").Text="历史表现";
        T("DailyFoot").Text="入选日收盘至第 N 个交易日，前复权口径。未计费用或滑点，历史表现不代表未来。";
        var h=Tracking.Read();var tabs=new StackPanel{Orientation=Orientation.Horizontal};
        foreach(string key in new[]{"W","R","Q"}){
            var button=ActionButton(key=="W"?"综合榜":key=="R"?"观察日报":"量化快照",()=>{seriesKey=key;DisplayDay();});
            button.Background=key==seriesKey?blue:Brushes.Transparent;button.Foreground=key==seriesKey?Brushes.White:muted;tabs.Children.Add(button);
        }
        body.Children.Add(tabs);
        var rows=h.records.Where(x=>x.series==seriesKey).ToList();
        body.Children.Add(Para("截至 "+(h.through??"尚未更新")+"    ·    共 "+rows.Count+" 条入选记录    ·    基准为沪深 300",13,muted,10));
        var summary=new StackPanel();
        summary.Children.Add(TableLine(new[]{"交易日","样本","命中率","均收益","最深回撤","平均超额"},true));
        foreach(int n in Tracking.Horizons){
            var t=Tracking.Summary(rows,n);
            summary.Children.Add(TableLine(new[]{n+" 日",t.count.ToString(),t.count==0?"—":Plain((double)t.up/t.count),t.count==0?"—":Pct(t.mean),t.count==0?"—":Plain(t.worst),t.count==0?"—":Pct(t.excess)},false));
        }
        var frame=PanelBox(summary,"#D9E7EFFF");frame.Margin=new Thickness(0,12,0,10);body.Children.Add(frame);
        body.Children.Add(Para("命中指期末上涨。超额为个股涨跌幅减同期沪深 300 涨跌幅，回撤取各样本区间内最深值。未到期、缺价不计入统计。",12,muted));
        foreach(var group in rows.GroupBy(o=>o.day).OrderByDescending(g=>g.Key)){
            SmallTitle(body,group.Key);
            body.Children.Add(TableLine(new[]{"入选股票","1 日","3 日","5 日","10 日"},true));
            foreach(var o in group){
                var grid=TableLine(new[]{o.name}.Concat(Tracking.Horizons.Select(n=>{
                    var x=o.results.FirstOrDefault(z=>z.n==n);return x==null?"待观察":Pct(x.stock);
                })).ToArray(),false);
                grid.ToolTip=o.code+"\n"+string.Join("\n",o.results.Select(x=>x.end+"  指数 "+Pct(x.benchmark)+"  超额 "+Pct(x.stock-x.benchmark)));
                body.Children.Add(grid);
            }
        }
        if(rows.Count==0)body.Children.Add(Para("这类榜单还没有入选记录。",14,muted,20));
    }
}
