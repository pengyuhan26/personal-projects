using System;
using System.IO;
using System.Linq;
using System.Collections.Generic;
using System.Threading;
using System.Globalization;

public class Outcome {
    public int n;
    public string end;
    public double stock,benchmark,draw;
}
public class Observation {
    public string series,day,code,name;
    public List<Outcome> results=new List<Outcome>();
    public string Key(){return series+"|"+day+"|"+code;}
}
public class History {
    public string through;
    public List<Observation> records=new List<Observation>();
}
public class HorizonStats {
    public int count,up,beat;
    public double mean,excess,worst;
}
public static class Tracking {
    public static readonly int[] Horizons={1,3,5,10};
    public static string FileName=Path.Combine(AppDomain.CurrentDomain.BaseDirectory,"跟踪记录","表现.json");
    public static History Read(){
        if(!File.Exists(FileName))return new History();
        var h=WideFeed.Json().Deserialize<History>(File.ReadAllText(FileName));
        if(h==null||h.records==null||h.records.Any(x=>x==null||x.results==null||!Daily.GoodDate(x.day)||!Market.Valid(Wide.Code(x.code))))throw new InvalidDataException("跟踪记录异常");
        return h;
    }
    public static HorizonStats Summary(IEnumerable<Observation> rows,int n){
        var xs=rows.SelectMany(o=>o.results).Where(p=>p.n==n).ToArray();
        if(xs.Length==0)return new HorizonStats();
        return new HorizonStats{count=xs.Length,up=xs.Count(x=>x.stock>0),beat=xs.Count(x=>x.stock>x.benchmark),
            mean=xs.Average(x=>x.stock),excess=xs.Average(x=>x.stock-x.benchmark),worst=xs.Min(x=>x.draw)};
    }
    public static List<Outcome> Calculate(string day,SortedDictionary<string,double> index,Dictionary<string,double> prices){
        var future=index.Where(x=>string.CompareOrdinal(x.Key,day)>=0).Take(11).ToArray();
        var list=new List<Outcome>();
        if(future.Length==0||future[0].Key!=day||future[0].Value<=0||!prices.ContainsKey(day)||!(prices[day]>0))return list;
        double peak=prices[day],draw=0;
        for(int j=1;j<future.Length;j++){
            string end=future[j].Key;
            if(!prices.ContainsKey(end)||!(prices[end]>0)||!(future[j].Value>0))break;
            double last=prices[end];peak=Math.Max(peak,last);draw=Math.Min(draw,last/peak-1);
            if(Horizons.Contains(j))list.Add(new Outcome{n=j,end=end,stock=last/prices[day]-1,benchmark=future[j].Value/future[0].Value-1,draw=draw});
        }
        return list;
    }
    static IEnumerable<Observation> Discover(){
        var rows=new List<Observation>();
        if(Directory.Exists(Wide.Root))foreach(var file in Directory.GetFiles(Wide.Root,"*.json")){
            try{
                var day=Wide.Read(file);
                foreach(var p in day.picks)rows.Add(new Observation{series="W",day=day.day,code=p.code,name=p.name});
            }catch{}
        }
        if(Directory.Exists(Daily.Root))foreach(var file in Directory.GetFiles(Daily.Root,"*.json")){
            try{
                bool local=file.EndsWith(".quant.json");var r=Daily.Load(file);
                if(!Daily.Valid(r,local)||file!=Daily.FileFor(r.tradeDate,local))continue;
                foreach(var p in r.candidates)rows.Add(new Observation{series=local?"Q":"R",day=r.tradeDate,code=p.code,name=p.name});
            }catch{}
        }
        return rows;
    }
    public static bool Current(string day){
        try{
            if(!File.Exists(FileName))return false;
            var now=System.IO.File.GetLastWriteTimeUtc(FileName);
            return new[]{Wide.Root,Daily.Root}.All(root=>!Directory.Exists(root)||Directory.GetFiles(root,"*.json").All(x=>File.GetLastWriteTimeUtc(x)<=now))&&Read().through==day;
        }catch{return false;}
    }
    public static void Refresh(string day,Action<string> note){
        note("核对入选历史和沪深 300");
        var history=Read();var known=history.records.ToDictionary(x=>x.Key());
        foreach(var o in Discover())if(!known.ContainsKey(o.Key()))known.Add(o.Key(),o);
        var index=WideFeed.Index(day);
        bool incomplete=false;
        foreach(var group in known.Values.Where(x=>x.results.Count<4&&string.CompareOrdinal(x.day,day)<0&&index.ContainsKey(x.day)).GroupBy(x=>x.code)){
            try{
                var series=Market.TrainingBars(Wide.Code(group.Key),day,()=>Thread.Sleep(800),true).ToDictionary(a=>a.Label,a=>a.Price);
                foreach(var o in group){
                    var observed=Calculate(o.day,index,series);
                    if(observed.Count>=o.results.Count)o.results=observed;
                    if(!series.ContainsKey(day)&&observed.Count<4)incomplete=true;
                }
            }catch{incomplete=true;}
        }
        history.records=known.Values.OrderByDescending(o=>o.day).ToList();
        if(!incomplete)history.through=day;
        else if(history.through==day)history.through=null;
        WideFeed.Atomic(FileName,WideFeed.Json().Serialize(history));
        if(incomplete)throw new InvalidDataException("部分历史报价暂缺，已保留有效样本");
    }
}
internal static class EndOfDay {
    public static string Day(){return Daily.Target(Market.Now.AddMinutes(-30));}
    public static bool Ready(string d){return File.Exists(Wide.FileFor(d))&&Tracking.Current(d);}
    public static int Update(Action<string> note,bool trackOnly=false){
        string d=Day();
        Directory.CreateDirectory(WideFeed.Root);
        FileStream handle;
        try{handle=new FileStream(Path.Combine(WideFeed.Root,"收盘更新.lock"),FileMode.OpenOrCreate,FileAccess.Write,FileShare.None);}
        catch(IOException){note("另一实例正在更新");return 7;}
        using(handle){
            int status=0;var errors=new List<string>();
            if(!trackOnly)try{Wide.Build(d,note);}catch(Exception e){errors.Add("综合筛选未完成 · "+e.Message);status=8;}
            try{Tracking.Refresh(d,note);}catch(Exception e){errors.Add("跟踪数据尚未齐全 · "+e.Message);status=9;}
            string msg=errors.Count==0?"已更新至 "+d:string.Join(" / ",errors);
            WideFeed.Atomic(Path.Combine(WideFeed.Root,trackOnly?"跟踪状态.txt":"状态.txt"),msg);
            note(msg);return status;
        }
    }
}
