using System;
using System.IO;
using System.Globalization;
using System.Linq;
using System.Collections.Generic;
using System.Threading;
using System.Text;
using System.Web.Script.Serialization;

public class DailySource { public string title {get;set;} public string url {get;set;} }
public class DailyPick {
    public string code {get;set;} public string name {get;set;} public string quality {get;set;}
    public string rationale {get;set;} public string catalyst {get;set;} public string counterEvidence {get;set;}
    public string invalidation {get;set;} public DailySource[] sources {get;set;}
}
public class DailyReport {
    public string tradeDate {get;set;} public string status {get;set;} public string summary {get;set;}
    public bool tradingDayVerified {get;set;} public DailyPick[] candidates {get;set;} public bool testOnly {get;set;}
    public string origin {get;set;}
}
public class Daily {
    public static readonly string Root=Path.Combine(AppDomain.CurrentDomain.BaseDirectory,"收盘观察");
    public static string Day(DateTime t){return t.ToString("yyyy-MM-dd",CultureInfo.InvariantCulture);}
    public static bool GoodDate(string d){
        DateTime t;
        if(!DateTime.TryParseExact(d,"yyyy-MM-dd",CultureInfo.InvariantCulture,DateTimeStyles.None,out t))return false;
        var now=Market.Now;
        return t.DayOfWeek!=DayOfWeek.Saturday&&t.DayOfWeek!=DayOfWeek.Sunday&&
            (t<now.Date||(t==now.Date&&now.Hour>=15));
    }
    public static bool Safe(string url){
        Uri u;
        return Uri.TryCreate(url,UriKind.Absolute,out u)&&u.Scheme=="https"&&u.IsDefaultPort&&string.IsNullOrEmpty(u.UserInfo)&&
            new[]{"sse.com.cn","szse.cn","cninfo.com.cn","gov.cn"}.Any(d=>u.IdnHost==d||u.IdnHost.EndsWith("."+d,StringComparison.Ordinal));
    }
    static bool Bad(string s){return string.IsNullOrWhiteSpace(s)||s.Length>4000||s.IndexOf('\0')>=0;}
    public static bool Valid(DailyReport r,bool local){
        if(r==null||!GoodDate(r.tradeDate)||Bad(r.summary)||r.testOnly||r.summary.StartsWith("【测试】")||r.candidates==null)return false;
        if(local){
            if(r.status!="quant"||r.origin!="澄盘"||r.candidates.Length!=3)return false;
        }else{
            if(!r.tradingDayVerified)return false;
            if(r.status=="no_match"||r.status=="insufficient_data")return r.candidates.Length==0;
            if(r.status!="selected"||r.candidates.Length<1||r.candidates.Length>3)return false;
        }
        var seen=new HashSet<string>();
        foreach(var pick in r.candidates){
            if(pick==null||Bad(pick.name)||pick.name.Length>40||Bad(pick.code)||!seen.Add(pick.code)||
                !Market.Valid((pick.code.StartsWith("6")?"sh":"sz")+pick.code)||Bad(pick.rationale))return false;
            if(local)continue;
            if(new[]{pick.catalyst,pick.quality,pick.counterEvidence,pick.invalidation}.Any(Bad)||pick.sources==null||
                pick.sources.Length>16||pick.sources.Any(s=>s==null||Bad(s.title)||Bad(s.url)||!Safe(s.url))||
                pick.sources.Select(s=>new Uri(s.url).GetLeftPart(UriPartial.Path)).Distinct().Count()<2)return false;
        }
        return true;
    }
    public static DailyReport Load(string file){
        if(new FileInfo(file).Length>512*1024)throw new InvalidDataException();
        return new JavaScriptSerializer().Deserialize<DailyReport>(File.ReadAllText(file,Encoding.UTF8));
    }
    public static string FileFor(string day,bool local){return Path.Combine(Root,day+(local?".quant.json":".json"));}
    public static void Write(DailyReport r,bool local){
        if(!Valid(r,local))throw new InvalidDataException("报告格式或来源不符合要求");
        Directory.CreateDirectory(Root);
        string output=FileFor(r.tradeDate,local),temp=output+"."+Guid.NewGuid().ToString("N")+".tmp";
        File.WriteAllText(temp,new JavaScriptSerializer().Serialize(r),new UTF8Encoding(false));
        if(File.Exists(output))File.Replace(temp,output,null);else File.Move(temp,output);
    }
    public static int Import(string input,bool pending=false){
        try{
            var r=Load(input);r.origin=pending?"待同步":"A 股观察";
            if(!Valid(r,false))return 2;
            if(pending&&File.Exists(FileFor(r.tradeDate,false)))return 6;
            Write(r,false);
            var saved=Load(FileFor(r.tradeDate,false));
            return Valid(saved,false)&&saved.summary==r.summary?0:3;
        }catch{return 2;}
    }
    public static string Target(DateTime now){
        var d=now.Hour>=16?now.Date:now.Date.AddDays(-1);
        while(d.DayOfWeek==DayOfWeek.Saturday||d.DayOfWeek==DayOfWeek.Sunday)d=d.AddDays(-1);
        return Day(d);
    }
    internal static DailyReport Quant(ScreenResult report){
        var list=report.Stocks.Where(x=>!x.Id.StartsWith("bj")).Take(3).ToArray();
        if(list.Length!=3||report.Stocks.Count*5<report.Requested.Length*4||!report.Stocks.Any(x=>x.Id.StartsWith("sh"))||
            !report.Stocks.Any(x=>x.Id.StartsWith("sz")))throw new InvalidDataException();
        var dr=new DailyReport{tradeDate=Day(report.Date),status="quant",origin="澄盘",
            summary="本地模型在 "+report.Stocks.Count+" 只有效样本中按未来 5 个交易日的预估相对表现排序，展示其中排名最靠前的 3 只沪深股票。仅使用价格数据，未核验事件和财报。",
            candidates=list.Select(p=>{
                var top=Enumerable.Range(0,p.Contributions.Length).OrderByDescending(i=>Math.Abs(p.Contributions[i])).Take(2)
                    .Select(i=>Ranking.Factors[i]+(p.Contributions[i]>0?"拉高":"拉低")+"模型得分");
                return new DailyPick{code=p.Id.Substring(2),name=p.Name,
                    rationale="样本排名 "+p.Rank+"    ·    前复权收盘 "+p.Prices.Last().ToString("0.00")+" 元\n"+
                        "近 5 日涨跌 "+p.Features[1].ToString("+0.00%;-0.00%;0.00%")+"，近 20 日涨跌 "+p.Features[2].ToString("+0.00%;-0.00%;0.00%")+"。"+string.Join("，",top)+"。",
                    counterEvidence="近 20 日日波动率 "+p.Features[4].ToString("0.00%")+"，最大回撤 "+p.Features[5].ToString("0.00%")+"。排名靠前仍可能下跌。"};
            }).ToArray()};
        return dr;
    }
    public static int Run(string[] pool){
        try{
            string target=Target(Market.Now);
            var path=FileFor(target,true);
            if(File.Exists(path)&&Valid(Load(path),true))return 0;
            var report=Ranking.Scan(pool,CancellationToken.None,(a,b)=>{});
            if(Day(report.Date)!=target)return 4;
            Write(Quant(report),true);return 0;
        }catch{return 5;}
    }
    public static int Command(){
        string file=Path.Combine(AppDomain.CurrentDomain.BaseDirectory,"自选与设置.json");
        var p=File.Exists(file)?new JavaScriptSerializer().Deserialize<Preferences>(File.ReadAllText(file)):new Preferences();
        return Run(Ranking.Pool(p.List.Keys));
    }
}
