using System;
using System.Linq;
using System.IO;
using System.Collections.Generic;
using System.Threading.Tasks;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Media;
using System.Windows.Media.Imaging;
using System.Windows.Shapes;
using System.Windows.Controls.Primitives;
using System.Windows.Threading;
using System.Globalization;
partial class ChengPan {
    bool retry;
    async void Refresh(){
        if(busy){retry=true;return;}
        busy=true;
        var ids=cfg.List.Keys.ToArray();
        var batch=new Dictionary<string,Quote>();
        var priorDate=data.ContainsKey(selected)?data[selected].Time.Date:DateTime.MinValue;
        try{if(!offline)batch=await Task.Run(()=>Market.Quotes(ids));}catch{}
        ok.Clear();
        foreach(var p in batch)if(cfg.List.ContainsKey(p.Key)){
            data[p.Key]=p.Value;cfg.List[p.Key]=p.Value.Name;ok.Add(p.Key);
        }
        last=Market.Now;busy=false;
        next=last.AddSeconds(ok.Count!=cfg.List.Count?Math.Max(10,cfg.Seconds):Market.Active(last)?cfg.Seconds:60);
        Render();
        if(priorDate!=DateTime.MinValue&&data.ContainsKey(selected)&&data[selected].Time.Date!=priorDate)LoadChart();
        if(retry){retry=false;Refresh();}
    }
    void Render(){
        Rows();
        Quote q;data.TryGetValue(selected,out q);
        bool stale=Stale(selected),active=Market.Active(Market.Now);
        var bad=cfg.List.Keys.Count(x=>Stale(x));
        bool failed=last!=default(DateTime)&&bad>0;
        string status=cfg.List.Count==0?"等待添加":last==default(DateTime)?"连接中":failed?
            (ok.Count==0?"连接异常":bad+" 只未更新"):active?"盘中刷新":"非交易时段";
        T("State").Text=status+(last==default(DateTime)?"":"    "+last.ToString("HH:mm:ss"));
        V<Ellipse>("Lamp").Fill=failed?Hex("#E58423"):active?fall:Hex("#62749A");
        var feeds=string.Join(" / ",ok.Select(x=>data[x].Source).Distinct());
        T("Foot").Text=saveError?"设置文件异常，请检查目录":cfg.Mini?status+"   "+(last==default(DateTime)?"":last.ToString("HH:mm:ss")):
            failed?(ok.Count==0?"行情获取失败，正在重试":"部分行情可能过期，旧报价已标灰"):
            (feeds==""?"沪深北 A 股":feeds+"行情   ·   沪深北 A 股")+"   ·   数据可能延迟";
        T("Rate").Text=cfg.Mini?"":active?cfg.Seconds+" 秒刷新":"盘外降低刷新频率";
        T("Company").Text=selected==""?"添加自选股":cfg.List[selected];
        T("Code").Text=selected==""?"A 股":Market.Exchange(selected)+"  "+selected.Substring(2);
        T("Stamp").Text=q==null?"":(stale?"旧报价":q.Source)+"  "+q.Time.ToString("MM-dd  HH:mm:ss");
        T("Price").Text=q==null?"—":Price(q.Price);
        T("Price").Foreground=stale?muted:ink;
        T("Delta").Text=q==null?"":!q.Comparable?"暂无涨跌幅":Signed(q.Change)+"   "+Signed(q.Percent)+"%";
        T("Delta").Foreground=q==null||stale?muted:ColorFor(q.Change);
        var facts=V<UniformGrid>("Facts");facts.Children.Clear();
        var labels=new[]{"今开","最高","成交额","昨收","最低","振幅"};
        var values=q==null?Enumerable.Repeat("—",6).ToArray():new[]{Price(q.Open),Price(q.High),
            q.Turnover<=0?"—":q.Turnover>=1e8?(q.Turnover/1e8).ToString("0.00")+" 亿":(q.Turnover/1e4).ToString("0.00")+" 万",
            Price(q.Previous),Price(q.Low),q.Previous>0&&q.Low>0?((q.High-q.Low)/q.Previous*100).ToString("0.00")+"%":"—"};
        for(int i=0;i<6;i++){
            var g=new StackPanel{Margin=new Thickness(1,i<3?0:12,0,0)};
            g.Children.Add(Label(labels[i],12,muted));
            g.Children.Add(Label(values[i],17,stale?muted:ink,true));facts.Children.Add(g);
        }
        Draw();
    }
    void Periods(){
        var box=V<StackPanel>("Periods");box.Children.Clear();
        foreach(var i in Enumerable.Range(0,4)){
            var b=ActionButton(new[]{"分时","近一月","近三月","近一年"}[i],()=>{
                period=i;chart=null;Periods();LoadChart();
            });
            b.Background=i==period?Brushes.White:Brushes.Transparent;
            b.Foreground=i==period?blue:muted;b.Width=64;b.Height=29;b.Padding=new Thickness(0);
            box.Children.Add(b);
        }
    }
    async void LoadChart(){await UpdateChart();}
    async Task UpdateChart(){
        int job=++chartTicket;string id=selected;int p=period;
        chartNext=Market.Now.AddSeconds(p==0?35:180);
        chartStatus="正在加载走势…";Draw();
        if(id==""||cfg.Mini)return;
        Series result=null;
        try{if(!offline)result=await Task.Run(()=>Market.Chart(id,p));}catch{}
        if(job!=chartTicket)return;
        if(result!=null&&result.Points.Count>1){chart=result;chartStatus="";}
        else chartStatus=result==null?"暂时无法获取走势":"该时段数据不足";
        Draw();
    }
    Canvas canvas{get{return V<Canvas>("Plot");}}
    double x0=4,x1,y0=16,y1,lo,hi;
    double X(StockPoint point){return x0+point.X*(x1-x0);}
    double Y(double price){return y1-(price-lo)/(hi-lo)*(y1-y0);}
    void Put(FrameworkElement el,double x,double y){
        Canvas.SetLeft(el,x);Canvas.SetTop(el,y);canvas.Children.Add(el);
    }
    Line Rule(double a,double b,double c,double d,Brush color){
        var l=new Line{X1=a,Y1=b,X2=c,Y2=d,Stroke=color,StrokeThickness=1,IsHitTestVisible=false};
        canvas.Children.Add(l);return l;
    }
    void Dot(double x,double y,double radius,Brush fill){
        Put(new Ellipse{Width=radius*2,Height=radius*2,Fill=fill,IsHitTestVisible=false},x-radius,y-radius);
    }
    int permanent;
    void Draw(){
        var area=canvas;area.Children.Clear();permanent=0;
        x1=area.ActualWidth-62;y1=area.ActualHeight-31;
        T("ChartInfo").Text="";
        if(x1<100||y1<45)return;
        if(chart==null){
            Put(Label(selected==""?"从左侧搜索并添加股票":chartStatus,13,muted),x1/2-30,y1/2);
            permanent=area.Children.Count;return;
        }
        var pts=chart.Points;
        string day=chart.Date;
        if(day.Length==8)day=day.Substring(4,2)+"/"+day.Substring(6,2);
        T("ChartInfo").Text=(chartStatus!=""?"上次数据  ":"")+day+"  ·  "+(period==0?"分时 "+pts.Last().Label:"前复权收盘价");
        lo=pts.Min(a=>a.Price);hi=pts.Max(a=>a.Price);
        Quote q;data.TryGetValue(selected,out q);
        double prev=(q!=null&&period==0&&chart.Date==q.Time.ToString("yyyyMMdd"))?q.Previous:0;
        if(prev>0){hi=Math.Max(hi,prev);lo=Math.Min(lo,prev);}
        double pad=Math.Max(.02,(hi-lo)*.1);hi+=pad;lo-=pad;
        var grid=Hex("#20476899");
        for(int i=0;i<=4;i++){
            double y=y0+i*(y1-y0)/4;
            Rule(x0,y,x1,y,grid);
            Put(Label((hi-(hi-lo)*i/4).ToString("0.00"),11.5,muted),x1+9,y-9);
            string value=period==0?new[]{"09:30","10:30","11:30 / 13:00","14:00","15:00"}[i]:
                pts[(int)Math.Round(i*(pts.Count-1)/4.0)].Label.Substring(5).Replace("-","/");
            var lbl=Label(value,11.5,muted);lbl.Measure(new Size(200,30));
            Put(lbl,x0+(x1-x0)*i/4-lbl.DesiredSize.Width*(i==0?0:i==4?1:.5),y1+9);
        }
        if(prev>0)Rule(x0,Y(prev),x1,Y(prev),Hex("#877084A9")).StrokeDashArray=new DoubleCollection{4,4};
        var line=new Polyline{Stroke=Hex("#4064F1"),StrokeThickness=2.15,StrokeLineJoin=PenLineJoin.Round};
        var shade=new Polygon{Fill=new LinearGradientBrush(Color.FromArgb(72,79,122,255),Color.FromArgb(1,85,161,255),90)};
        foreach(var a in pts){var z=new Point(X(a),Y(a.Price));line.Points.Add(z);shade.Points.Add(z);}
        var lastPt=pts.Last();double endX=X(lastPt),endY=Y(lastPt.Price);
        shade.Points.Add(new Point(endX,y1));shade.Points.Add(new Point(X(pts.First()),y1));
        area.Children.Add(shade);area.Children.Add(line);
        Dot(endX,endY,7,Hex("#335271FF"));Dot(endX,endY,4.7,Brushes.White);Dot(endX,endY,3.4,blue);
        permanent=area.Children.Count;
    }
    void ClearHover(){while(canvas.Children.Count>permanent)canvas.Children.RemoveAt(canvas.Children.Count-1);}
    void Hover(double x){
        ClearHover();
        if(chart==null||x1<100||y1<45||x>x1+4)return;
        var pt=chart.Points.OrderBy(a=>Math.Abs(X(a)-x)).First();
        var px=X(pt);var py=Y(pt.Price);
        Rule(px,y0,px,y1,Hex("#995774E6")).StrokeDashArray=new DoubleCollection{3,3};
        Dot(px,py,5,Brushes.White);Dot(px,py,3.5,blue);
        var box=new Border{CornerRadius=new CornerRadius(7),Padding=new Thickness(10,5,10,5),Background=Hex("#ED23385F"),
            Child=Label(pt.Label+"    "+Price(pt.Price),12.5,Brushes.White,true),IsHitTestVisible=false};
        box.Measure(new Size(260,50));
        Put(box,Math.Max(0,Math.Min(x1-box.DesiredSize.Width,px-box.DesiredSize.Width/2)),py>54?py-41:py+12);
    }
    async Task Capture(string name){
        w.UpdateLayout();await Dispatcher.Yield(DispatcherPriority.ApplicationIdle);
        var el=V<Grid>("Root");var image=new RenderTargetBitmap((int)el.ActualWidth,(int)el.ActualHeight,96,96,PixelFormats.Pbgra32);
        image.Render(el);var enc=new PngBitmapEncoder();enc.Frames.Add(BitmapFrame.Create(image));
        using(var stream=File.Create(name+".png"))enc.Save(stream);
    }
    async Task Preview(){
        try{
            Refresh();await UpdateChart();while(busy)await Task.Delay(80);
            await Capture(offline?"offline":"main");
            if(!offline){
                cfg.Mini=true;Mode();await Capture("mini");
                cfg.Mini=false;Mode();w.Width=910;w.Height=608;period=2;Periods();await UpdateChart();await Capture("quarter");
                B("Settings").RaiseEvent(new RoutedEventArgs(Button.ClickEvent));await Capture("options");CloseOptions();
                query.Text="茅台";await Task.Delay(1500);await Capture("search");
                query.Clear();offline=true;Refresh();await Capture("stale");
                if(T("Stamp").Text.IndexOf("旧报价")!=0)throw new Exception("Missing stale indicator");
                var id=selected;var saved=cfg.List[id];
                Remove(id);if(cfg.List.ContainsKey(id))throw new Exception("Remove failed");
                Choose(new KeyValuePair<string,string>(id,saved));
                cfg.Seconds=10;cfg.Alpha=82;Save();
                cfg=new Preferences();Load();
                if(cfg.Selected!=id||cfg.Seconds!=10||cfg.Alpha!=82||cfg.List.Count!=6||saveError)throw new Exception("Save/load failed");
                cfg.Mini=true;Mode();await Capture("mini-stale");
            }
        }catch(Exception e){File.WriteAllText("error.log",e.ToString());Environment.ExitCode=1;}
        w.Close();
    }
}
