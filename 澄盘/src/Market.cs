using System;
using System.Collections.Generic;
using System.Linq;
using System.Globalization;
using System.Net;
using System.IO;
using System.Text;
using System.Text.RegularExpressions;
using System.Web.Script.Serialization;

public class Quote {
    public string Id, Name, Source;
    public DateTime Time;
    public double Price, Previous, Open, High, Low, Turnover;
    public double Change { get {return Price-Previous;} }
    public double Percent { get {return Previous>0?Change/Previous*100:0;} }
    public bool Comparable {get{return Previous>0 && Price>0;}}
}
public class StockPoint {
    public string Label;
    public double Price, X;
    public StockPoint(string label,double price,double x){Label=label;Price=price;X=x;}
}
public class Series {
    public List<StockPoint> Points=new List<StockPoint>();
    public string Date="";
    public DateTime Fetched;
}
public static class Market {
    class Client:WebClient {
        protected override WebRequest GetWebRequest(Uri uri) {
            var r=(HttpWebRequest)base.GetWebRequest(uri);
            r.Timeout=5500;r.ReadWriteTimeout=5500;
            r.AutomaticDecompression=DecompressionMethods.GZip|DecompressionMethods.Deflate;
            return r;
        }
    }
    public static DateTime Now {get{return DateTime.UtcNow.AddHours(8);}}
    public static bool Active(DateTime t) {
        int n=t.Hour*100+t.Minute;
        return t.DayOfWeek!=DayOfWeek.Saturday && t.DayOfWeek!=DayOfWeek.Sunday &&
            ((n>=915 && n<=1130)||(n>=1300 && n<=1500));
    }
    internal static string Get(string url,bool utf=false) {
        using(var web=new Client()){
            web.Headers["User-Agent"]="ChengPan/1.0 (Windows)";
            if(url.StartsWith("https://hq.sinajs.cn/"))web.Headers["Referer"]="https://finance.sina.com.cn/";
            return (utf?Encoding.UTF8:Encoding.GetEncoding(936)).GetString(web.DownloadData(url));
        }
    }
    public static bool Valid(string id){
        return id!=null && Regex.IsMatch(id,@"^(sh(60[0135]|688)\d{3}|sz(00[0123]|30[01])\d{3}|bj920\d{3})$");
    }
    public static string Exchange(string id){return id.StartsWith("sh")?"沪市":id.StartsWith("sz")?"深市":"北交所";}
    static double Num(string v) {
        double x;return double.TryParse(v,NumberStyles.Float,CultureInfo.InvariantCulture,out x)&&!double.IsInfinity(x)&&!double.IsNaN(x)?x:0;
    }
    public static Dictionary<string,Quote> Parse(string text,bool sina){
        var result=new Dictionary<string,Quote>();
        foreach(Match m in Regex.Matches(text,"(?:v_|hq_str_)((?:sh|sz|bj)[0-9]{6})=\"([^\"]+)\"")){
            string id=m.Groups[1].Value;
            var a=m.Groups[2].Value.Split(sina?',':'~');
            if(!Valid(id)||a.Length<(sina?32:38))continue;
            DateTime ts;
            if(!DateTime.TryParseExact(sina?a[30]+" "+a[31]:a[30],sina?"yyyy-MM-dd HH:mm:ss":"yyyyMMddHHmmss",
                CultureInfo.InvariantCulture,DateTimeStyles.None,out ts))continue;
            var q=new Quote{Id=id,Name=a[sina?0:1].Trim(),Time=ts,Source=sina?"新浪":"腾讯",
                Price=Num(a[3]),Previous=Num(a[sina?2:4]),Open=Num(a[sina?1:5]),
                High=Num(a[sina?4:33]),Low=Num(a[sina?5:34]),Turnover=sina?Num(a[9]):Num(a[37])*10000};
            if(q.Name.Length>0 && (q.Price>0||q.Previous>0))result[id]=q;
        }
        return result;
    }
    public static Dictionary<string,Quote> Fetch(string[] ids,bool sina){
        var list=ids.Where(Valid).Distinct().ToArray();
        if(list.Length==0)return new Dictionary<string,Quote>();
        return Parse(Get((sina?"https://hq.sinajs.cn/list=":"https://qt.gtimg.cn/q=")+string.Join(",",list)),sina);
    }
    public static Dictionary<string,Quote> Quotes(string[] ids) {
        var all=new Dictionary<string,Quote>();
        try{all=Fetch(ids,false);}catch(WebException){}
        string[] missing=ids.Where(i=>!all.ContainsKey(i)).ToArray();
        if(missing.Length>0)try{foreach(var kv in Fetch(missing,true))all[kv.Key]=kv.Value;}catch(WebException){}
        return all;
    }
    public static Dictionary<string,string> Search(string key) {
        var hits=new Dictionary<string,string>();
        if(Regex.IsMatch(key,@"^\d{6}$")){
            var ids=new[]{"sh"+key,"sz"+key,"bj"+key}.Where(Valid).ToArray();
            foreach(var p in Quotes(ids))hits[p.Key]=p.Value.Name;
        }else{
            string s=Get("https://smartbox.gtimg.cn/s3/?v=2&q="+Uri.EscapeDataString(key)+"&t=all");
            foreach(string row in s.Substring(s.IndexOf('=')+1).Trim('"',';','\r','\n').Split('^')){
                var a=row.Split('~');
                if(a.Length>=3 && Valid(a[0]+a[1]))hits[a[0]+a[1]]=Regex.Unescape(a[2]);
            }
        }
        return hits;
    }
    static Series EastDaily(string id,int limit){
        if(!Valid(id))throw new ArgumentException();
        string url="https://push2his.eastmoney.com/api/qt/stock/kline/get?secid="+(id.StartsWith("sh")?"1.":"0.")+id.Substring(2)+
            "&fields1=f1,f2,f3,f4,f5,f6&fields2=f51,f52,f53,f54,f55,f56,f57,f58,f59,f60,f61&klt=101&fqt=1&end=20500101&lmt=250";
        var json=new JavaScriptSerializer().Deserialize<Dictionary<string,object>>(Get(url,true));
        var raw=(Dictionary<string,object>)json["data"];
        if(raw==null||raw["code"].ToString()!=id.Substring(2))throw new InvalidDataException();
        var series=new Series{Fetched=Now};
        foreach(var v in (System.Collections.IEnumerable)raw["klines"]){
            string[] row=v.ToString().Split(',');
            if(row.Length>5&&Num(row[2])>0&&Num(row[5])>0)series.Points.Add(new StockPoint(row[0],Num(row[2]),0));
        }
        if(series.Points.Count>limit)series.Points.RemoveRange(0,series.Points.Count-limit);
        for(int i=0;i<series.Points.Count;i++)series.Points[i].X=(double)i/Math.Max(1,series.Points.Count-1);
        if(series.Points.Count>0)series.Date=series.Points.Last().Label.Replace("-","");
        return series;
    }
    public static StockPoint[] TrainingBars(string id,string cutoff,Action throttle,bool wide=false){
        if(!Valid(id))throw new ArgumentException();
        string dir=Path.Combine(AppDomain.CurrentDomain.BaseDirectory,wide?"综合日线":"日线缓存");
        string file=Path.Combine(dir,id+".txt");
        try{
            if(File.Exists(file)){
                var lines=File.ReadAllLines(file);
                if(lines.Length>201&&lines[0]==cutoff){
                    var bars=lines.Skip(1).Select(s=>s.Split(',')).Select(a=>new StockPoint(a[0],Num(a[1]),0)).ToArray();
                    if((!wide||bars.Last().Label==cutoff)&&bars.All(p=>p.Price>0&&string.CompareOrdinal(p.Label,cutoff)<=0))return bars;
                }
            }
        }catch(IOException){}catch(UnauthorizedAccessException){}catch(IndexOutOfRangeException){}
        throttle();
        Series series;
        if(wide){
            try{series=TxChart(id,3);}
            catch{series=EastDaily(id,250);}
            if(series.Points.Count<201)try{series=EastDaily(id,250);}catch{}
        }else{
            try{series=EastDaily(id,250);}catch{series=TxChart(id,3);}
        }
        var result=series.Points.Where(p=>string.CompareOrdinal(p.Label,cutoff)<=0).ToArray();
        if(result.Length>=201)try{
            Directory.CreateDirectory(dir);
            var lines=new[]{cutoff}.Concat(result.Select(p=>p.Label+","+p.Price.ToString("R",CultureInfo.InvariantCulture)));
            File.WriteAllLines(file,lines);
        }catch(IOException){}catch(UnauthorizedAccessException){}
        return result;
    }
    public static Series Chart(string id,int period) {
        if(!Valid(id))throw new ArgumentException();
        bool minute=period==0;
        if(!minute)try{
            var daily=EastDaily(id,new[]{0,22,66,250}[period]);
            if(daily.Points.Count>1)return daily;
        }catch(Exception){}
        return TxChart(id,period);
    }
    static Series TxChart(string id,int period){
        bool minute=period==0;
        string url="https://web.ifzq.gtimg.cn/appstock/app/"+(minute?"minute/query?code="+id:
            "fqkline/get?param="+id+",day,,,"+new[]{0,22,66,250}[period]+",qfq");
        var json=new JavaScriptSerializer().Deserialize<Dictionary<string,object>>(Get(url,true));
        var stock=(Dictionary<string,object>)((Dictionary<string,object>)json["data"])[id];
        var series=new Series{Fetched=Now};
        if(minute){
            var day=(Dictionary<string,object>)stock["data"];
            if(day.ContainsKey("date"))series.Date=day["date"].ToString().Replace("-","");
            foreach(var line in (System.Collections.IEnumerable)day["data"]){
                var parts=line.ToString().Split(' ');
                if(parts.Length<2||parts[0].Length!=4)continue;
                int tm=(int)Num(parts[0]), t=tm/100*60+tm%100;
                double price=Num(parts[1]);
                if(price>0 && t>=570 && t<=900 && (t<=690||t>=780))
                    series.Points.Add(new StockPoint(parts[0].Insert(2,":"),price,(t-570-(t>=780?90:0))/240.0));
            }
        }else{
            foreach(var item in (System.Collections.IEnumerable)stock[stock.ContainsKey("qfqday")?"qfqday":"day"]){
                var row=(System.Collections.IList)item;
                double price=Num(row[2].ToString());
                if(price>0)series.Points.Add(new StockPoint(row[0].ToString(),price,0));
            }
            for(int i=0;i<series.Points.Count;i++)series.Points[i].X=(double)i/Math.Max(1,series.Points.Count-1);
            if(series.Points.Count>0)series.Date=series.Points.Last().Label.Replace("-","");
        }
        return series;
    }
}
