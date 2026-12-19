using System;
using System.Text;
using System.Net;
using System.IO;
using System.Collections;
using System.Collections.Generic;
using System.Linq;
using System.Threading;
using System.Web.Script.Serialization;
using System.Globalization;
using System.Text.RegularExpressions;
using Map=System.Collections.Generic.Dictionary<string,object>;

public class Brief {
    public string title,link,day,note;
}
public class WidePick {
    public string code,name,sector,period,published;
    public double price,change,five,sixty,volume,money,turn,ratio,revenue,profit,roe,cash,earnings,income;
    public double quality,trend,active,model,score,draw,volatility,ma;
    public int modelRank;
    public List<Brief> events=new List<Brief>();
}
public class WideDay {
    public string day,created,source;
    public int total,valid,matched,eligible,aligned,newsCount;
    public List<WidePick> picks=new List<WidePick>();
    public List<Brief> context=new List<Brief>();
    public List<string> warnings=new List<string>();
}
internal static class Wide {
    public static readonly string Root=Path.Combine(AppDomain.CurrentDomain.BaseDirectory,"综合榜");
    public static string FileFor(string date){return Path.Combine(Root,date+".json");}
    public static string Code(string code){return (code.StartsWith("6")?"sh":"sz")+code;}
    static double N(Map m,string k){return WideFeed.N(m,k);}
    static string S(Map m,string k){return WideFeed.Txt(m,k);}
    static string D(Map m,string k){return WideFeed.Date(m,k);}
    static double Unit(double x){return Math.Max(0,Math.Min(1,x));}
    public static bool Valid(WideDay r){
        return r!=null&&Daily.GoodDate(r.day)&&r.total>=3500&&r.picks!=null&&r.picks.Count==3&&r.context!=null&&r.warnings!=null&&
            r.picks.All(p=>p!=null&&p.code!=null&&Market.Valid(Code(p.code))&&p.name!=null&&p.events!=null&&p.price>0&&p.score>=0&&p.score<=100.001)&&r.picks.Select(p=>p.code).Distinct().Count()==3;
    }
    public static WideDay Read(string file){
        var data=WideFeed.Json().Deserialize<WideDay>(File.ReadAllText(file));
        if(!Valid(data)||Path.GetFileName(file)!=data.day+".json")throw new InvalidDataException();
        return data;
    }
    static List<WidePick> Screen(WideDay r,List<Map> all,List<Map> reports){
        var balances=new Dictionary<string,Map>();
        var target=DateTime.ParseExact(r.day,"yyyy-MM-dd",CultureInfo.InvariantCulture);
        foreach(var f in reports){
            string sec=S(f,"SECUCODE");
            if(sec.Length!=9||(!sec.EndsWith(".SH")&&!sec.EndsWith(".SZ"))||D(f,"NOTICE_DATE")==""||
                string.CompareOrdinal(D(f,"NOTICE_DATE"),r.day)>0||string.CompareOrdinal(D(f,"UPDATE_DATE"),r.day)>0||
                string.CompareOrdinal(D(f,"REPORTDATE"),Daily.Day(target.AddDays(-220)))<0||string.CompareOrdinal(D(f,"REPORTDATE"),r.day)>0)continue;
            string id=sec.Substring(0,6);
            if(!balances.ContainsKey(id)||string.CompareOrdinal(D(f,"REPORTDATE"),D(balances[id],"REPORTDATE"))>0)balances[id]=f;
        }
        var candidates=new List<WidePick>();r.total=all.Count;
        foreach(var q in all){
            string code=S(q,"f12"),name=S(q,"f14");
            if(!Market.Valid(Code(code))||name==""||name.ToUpperInvariant().Contains("ST")||name.Contains("退")||
                !(N(q,"f124")>0)||!(N(q,"f2")>0)||!(N(q,"f5")>0))continue;
            var ts=new DateTime(1970,1,1).AddSeconds(N(q,"f124")).AddHours(8);
            if(ts.Date!=target||ts.Hour<15)continue;
            r.valid++;
            Map f;if(!balances.TryGetValue(code,out f))continue;
            r.matched++;
            var p=new WidePick{code=code,name=name,sector=S(q,"f100"),price=N(q,"f2"),change=N(q,"f3"),five=N(q,"f109"),sixty=N(q,"f24"),
                volume=N(q,"f5"),money=N(q,"f6"),turn=N(q,"f8"),ratio=N(q,"f10"),period=D(f,"REPORTDATE"),published=D(f,"NOTICE_DATE"),
                revenue=N(f,"YSTZ"),profit=N(f,"SJLTZ"),roe=N(f,"WEIGHTAVG_ROE"),cash=N(f,"MGJYXJJE"),earnings=N(f,"PARENT_NETPROFIT"),income=N(f,"TOTAL_OPERATE_INCOME")};
            if(new[]{p.change,p.five,p.sixty,p.volume,p.money,p.turn,p.ratio,p.revenue,p.profit,p.roe,p.cash,p.earnings,p.income}.Any(x=>double.IsNaN(x)||double.IsInfinity(x)))continue;
            if(p.volume<=0||p.money<100000000||p.turn<=0||p.turn>25||p.ratio<=0||p.earnings<=0||p.income<=0||p.roe<=0||Math.Abs(p.change)>=9.5)continue;
            // Scoring is cross-sectional research, not a calibrated return probability.
            p.quality=10*Unit((p.revenue+10)/45)+10*Unit((p.profit+10)/60)+10*Unit(p.roe/18)+10*Unit(p.cash/2);
            p.trend=8*Unit(1-Math.Abs(p.five-3)/13)+7*Unit(1-Math.Abs(p.sixty-15)/50);
            p.active=6*Unit(Math.Log10(p.money/1e8)/1.5)+6*Unit(p.ratio/1.8)+5*Unit(1-Math.Abs(p.turn-5)/10)+3*Unit(Math.Log10(1+p.volume/10000)/2);
            p.score=p.quality+p.trend+p.active;
            candidates.Add(p);
        }
        r.eligible=candidates.Count;
        if(r.valid<r.total*.8||r.matched<r.valid*.8||r.eligible<40)throw new InvalidDataException("行情或财报覆盖不足，暂停排名。");
        return candidates.OrderByDescending(x=>x.score).ThenBy(x=>x.code).Take(40).ToList();
    }
    static void Rescore(WideDay r,List<WidePick> initial,SortedDictionary<string,double> index,Action<string> note){
        var sessions=index.Keys.Skip(index.Count-201).ToArray();
        if(sessions.Length!=201)throw new InvalidDataException("指数日历不完整");
        var research=new ScreenResult{Stocks=new List<Candidate>(),Sessions=sessions};
        foreach(var p in initial){
            note("复核日线  "+(initial.IndexOf(p)+1)+" / "+initial.Count);
            var id=Code(p.code);
            try{
                var bars=Market.TrainingBars(id,r.day,()=>Thread.Sleep(900),true);
                var aligned=bars.Skip(Math.Max(0,bars.Length-201)).ToArray();
                if(!aligned.Select(x=>x.Label).SequenceEqual(sessions)||Math.Abs(aligned.Last().Price-p.price)>.025||
                   aligned.Skip(1).Where((v,i)=>Math.Abs(v.Price/aligned[i].Price-1)>.36).Any())continue;
                research.Stocks.Add(new Candidate{Id=id,Name=p.name,Prices=aligned.Select(x=>x.Price).ToArray()});
            }catch{}
        }
        r.aligned=research.Stocks.Count;
        if(r.aligned<25)throw new InvalidDataException("可对齐的入围日线不足 25 只，实际 "+r.aligned+" 只。");
        Ranking.Train(research,sessions);
        var results=new List<WidePick>();
        foreach(var s in research.Stocks){
            var p=initial.First(x=>Code(x.code)==s.Id);
            p.volatility=s.Features[4];p.draw=s.Features[5];p.ma=s.Features[6];
            p.modelRank=s.Rank;p.model=25.0*(r.aligned-s.Rank)/(r.aligned-1);p.score+=p.model;
            results.Add(p);
        }
        r.picks=results.OrderByDescending(x=>x.score).ThenBy(x=>x.code).Take(3).ToList();
    }
    static string Topic(string title){
        foreach(var item in new[]{"半导体|芯片|集成电路","新能源汽车|动力电池|汽车","光伏|风电|电力|能源","银行|贷款|货币|利率","医保|医药|药品","人工智能|算力|机器人","消费|零售|消费品","监管|风险|处罚|立案","基建|建设|规划|工程","进出口|贸易|关税","科技|制造|产业"}){
            var hit=Regex.Match(title,item);if(hit.Success)return hit.Value;
        }
        return "综合";
    }
    static void Context(WideDay r){
        string path=Path.Combine(WideFeed.Root,r.day);
        DateTime cutoff=DateTime.ParseExact(r.day+" 16:30","yyyy-MM-dd HH:mm",CultureInfo.InvariantCulture);
        try{
            var ps=WideFeed.Rows(WideFeed.Fetch("https://www.gov.cn/zhengce/zuixin/ZUIXINZHENGCE.json",Path.Combine(path,"政策.json")));
            foreach(var m in ps.Where(m=>D(m,"DOCRELPUBTIME")!=""&&string.CompareOrdinal(D(m,"DOCRELPUBTIME"),r.day)<=0&&
                string.CompareOrdinal(D(m,"DOCRELPUBTIME"),Daily.Day(cutoff.AddDays(-30)))>=0).Take(4)){
                string s=S(m,"TITLE");r.context.Add(new Brief{title=s,link=S(m,"URL"),day=D(m,"DOCRELPUBTIME"),note="政策 · "+Topic(s)});
            }
            if(r.context.Count==0)r.warnings.Add("近 30 日政策目录无可用条目");
        }catch{r.warnings.Add("政策目录暂不可用");}
        try{
            var stamp=(cutoff.AddHours(-8)-new DateTime(1970,1,1)).Ticks/10;
            var response=(Map)WideFeed.Fetch("https://np-weblist.eastmoney.com/comm/web/getFastNewsList?client=web&biz=web_724&fastColumn=102&sortEnd="+stamp+"&pageSize=100&req_trace=chengpan",Path.Combine(path,"财经.json"));
            var news=WideFeed.Rows(((Map)response["data"])["fastNewsList"]).Where(x=>D(x,"showTime")==r.day&&
                string.CompareOrdinal(S(x,"showTime"),r.day+" 16:30:00")<=0&&S(x,"title")!="").ToList();
            r.newsCount=news.Count;
            var groups=news.GroupBy(x=>Topic(S(x,"title"))).Where(g=>g.Key!="综合").OrderByDescending(g=>g.Count()).Take(5);
            foreach(var g in groups){
                var m=g.First();r.context.Add(new Brief{day=S(m,"showTime").Substring(0,16),title=S(m,"title"),link="https://finance.eastmoney.com/a/"+S(m,"code")+".html",note="快讯 · "+g.Key+"相关 "+g.Count()+" 条"});
            }
            if(news.Count==0)r.warnings.Add("未获取截止时点的快讯");
        }catch{r.warnings.Add("收盘快讯暂不可用");}
        foreach(var p in r.picks)try{
            var raw=(Map)WideFeed.Fetch("https://np-anotice-stock.eastmoney.com/api/security/ann?sr=-1&page_size=10&page_index=1&ann_type=A&stock_list="+p.code,Path.Combine(path,"公告"+p.code+".json"));
            foreach(var m in WideFeed.Rows(((Map)raw["data"])["list"])){
                string when=S(m,"display_time"),title=S(m,"title");
                if(when.Length<19||string.CompareOrdinal(when.Substring(0,19),r.day+" 16:30:00")>0||
                    string.CompareOrdinal(when,Daily.Day(cutoff.AddDays(-30)))<0||title=="")continue;
                var flag=Regex.IsMatch(title,"减持|处罚|诉讼|风险|质押|立案|冻结")?"风险线索":Regex.IsMatch(title,"回购|中标|投资|合同|增持")?"经营线索":"近期公告";
                p.events.Add(new Brief{title=title,day=when.Substring(0,10),note=flag,link="https://data.eastmoney.com/notices/detail/"+p.code+"/"+S(m,"art_code")+".html"});
                if(p.events.Count==3)break;
            }
        }catch{r.warnings.Add(p.name+"公告接口不可用");}
    }
    public static WideDay Build(string day,Action<string> note){
        if(!Daily.GoodDate(day))throw new InvalidDataException();
        string file=FileFor(day);
        if(File.Exists(file))return Read(file);
        var r=new WideDay{day=day,created=Market.Now.ToString("yyyy-MM-dd HH:mm")};
        var index=WideFeed.Index(day);
        var statements=WideFeed.Pages(day,true,note);
        List<Map> quotes;
        try{
            if(File.Exists(Path.Combine(WideFeed.Root,day,"报价0.txt")))throw new IOException();
            quotes=WideFeed.Pages(day,false,note);r.source="东方财富";
        }catch{
            quotes=WideFeed.Backup(day,note);r.source="巨潮清单 / 腾讯";
        }
        var initial=Screen(r,quotes,statements);
        note("进入复核 "+initial.Count);
        Rescore(r,initial,index,note);note("分析收盘快讯、政策和公告");
        Context(r);
        if(!Valid(r))throw new InvalidDataException();
        if(!File.Exists(file))WideFeed.Atomic(file,WideFeed.Json().Serialize(r));
        return Read(file);
    }
}
