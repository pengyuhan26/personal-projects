using System;
using System.Collections.Generic;
using System.Linq;
using System.IO;
using System.Globalization;
using System.Text;
using System.Text.RegularExpressions;
using System.Web.Script.Serialization;

internal sealed class Holding {
    public string Id,Name;
    public decimal Units,Cost,Mark;
    public decimal Value {get{return Units*Mark;}}
    public decimal Gain {get{return Units*(Mark-Cost);}}
}
internal static class Statement {
    static string[] Columns(string line,char sep){
        var cells=new List<string>();var field=new StringBuilder();bool inside=false;
        for(int i=0;i<line.Length;i++){
            char c=line[i];
            if(c=='"'){
                if(inside&&i+1<line.Length&&line[i+1]=='"'){field.Append(c);i++;}else inside=!inside;
            }else if(!inside&&c==sep){cells.Add(field.ToString().Trim());field.Clear();}
            else field.Append(c);
        }
        if(inside)throw new FormatException();
        cells.Add(field.ToString().Trim());return cells.ToArray();
    }
    static decimal Number(string raw){
        decimal d;
        if(!Regex.IsMatch(raw,@"^-?(?:[0-9]+|[0-9]{1,3}(?:,[0-9]{3})+)(?:\.[0-9]+)?$")||
            !decimal.TryParse(raw.Replace(",",""),NumberStyles.Float,CultureInfo.InvariantCulture,out d)||Math.Abs(d)>10000000000m)throw new FormatException();
        return d;
    }
    public static List<Holding> Read(string file){
        if(new FileInfo(file).Length>2*1024*1024)throw new FormatException();
        string text;
        try{text=File.ReadAllText(file,new UTF8Encoding(false,true));}
        catch(DecoderFallbackException){text=File.ReadAllText(file,Encoding.GetEncoding(936));}
        return Parse(text);
    }
    public static List<Holding> Parse(string text){
        var lines=text.TrimStart('\uFEFF').Split(new[]{'\r','\n'},StringSplitOptions.RemoveEmptyEntries);
        var result=new List<Holding>();
        int ci=-1,ni=-1,ui=-1,ai=-1,pi=-1;char sep=',';
        for(int line=0;line<lines.Length;line++){
            if(string.IsNullOrWhiteSpace(lines[line]))continue;
            if(ci<0){
                sep=lines[line].Contains("\t")?'\t':',';
                var h=Columns(lines[line],sep).Select(v=>Regex.Replace(v,@"[\s]|[（(](元|股|元/股)[)）]","")).ToArray();
                ci=Array.FindIndex(h,v=>new[]{"证券代码","股票代码","代码","证券编号"}.Contains(v));
                if(ci<0)continue;
                ni=Array.FindIndex(h,v=>new[]{"证券名称","证券简称","股票名称","名称"}.Contains(v));
                ui=Array.FindIndex(h,v=>new[]{"持仓数量","股份余额","股票余额","持仓股数","证券数量","证券余额","持有数量","当前持仓","数量","余额"}.Contains(v));
                ai=Array.FindIndex(h,v=>new[]{"成本价","摊薄成本价","成本均价","持仓成本价","买入均价"}.Contains(v));
                pi=Array.FindIndex(h,v=>new[]{"最新价","现价","市价","当前价","参考市价","证券市价","最新价格"}.Contains(v));
                if(ui<0||ai<0||pi<0)throw new FormatException("缺列");
                continue;
            }
            var a=Columns(lines[line],sep);
            if(a[0]=="合计"||a[0]=="总计")continue;
            if(a.Length<=new[]{ci,ui,ai,pi,ni}.Max())throw new FormatException();
            var code=a[ci].TrimStart('\'','=').ToLowerInvariant();
            var m=Regex.Match(code,@"^(sh|sz|bj)?([0-9]{6})(?:\.(sh|sz|bj))?$");
            if(!m.Success)throw new FormatException();
            code=m.Groups[2].Value;
            string id=(code.StartsWith("6")?"sh":code.StartsWith("92")?"bj":"sz")+code;
            if(!Market.Valid(id)||result.Any(r=>r.Id==id)||new[]{m.Groups[1].Value,m.Groups[3].Value}.Any(s=>s!=""&&s!=id.Substring(0,2)))throw new FormatException();
            var q=new Holding{Id=id,Name=ni>=0?a[ni]:code,Units=Number(a[ui]),Cost=Number(a[ai]),Mark=Number(a[pi])};
            if(q.Units<=0||q.Units!=Math.Truncate(q.Units)||q.Mark<=0||q.Name.Length>30)throw new FormatException();
            result.Add(q);
        }
        if(ci<0||result.Count==0)throw new FormatException();
        return result;
    }
}
internal sealed class PaperBook {
    public bool Enabled;
    public decimal Cash=100000m;
    public List<Holding> Lots=new List<Holding>();
    public List<string> Records=new List<string>();
    public string SignalDay="",Executed="",LastMark="";
    public int Rounds;
    public decimal Total(){return Cash+Lots.Sum(p=>p.Value);}
    public static string Day(DateTime d){return d.ToString("yyyy-MM-dd",CultureInfo.InvariantCulture);}
    public static bool Window(DateTime now){
        int t=now.Hour*100+now.Minute;
        return Market.Active(now)&&((t>=935&&t<1130)||(t>=1305&&t<1455));
    }
    public static PaperBook Read(string path){
        if(!File.Exists(path))return new PaperBook();
        var b=new JavaScriptSerializer().Deserialize<PaperBook>(File.ReadAllText(path));
        if(b==null||b.Cash<0||b.Lots==null||b.Lots.Count>5||b.Records==null||b.Lots.Any(l=>!Market.Valid(l.Id)||l.Cost<=0||l.Mark<=0||l.Units<=0)||
            b.Lots.Select(l=>l.Id).Distinct().Count()!=b.Lots.Count)throw new FormatException();
        if(b.Rounds>0){DateTime.ParseExact(b.SignalDay,"yyyy-MM-dd",CultureInfo.InvariantCulture);DateTime.ParseExact(b.Executed,"yyyy-MM-dd",CultureInfo.InvariantCulture);}
        return b;
    }
    public void Save(string file){
        string tmp=file+".tmp";File.WriteAllText(tmp,new JavaScriptSerializer().Serialize(this));
        if(File.Exists(file))File.Replace(tmp,file,null);else File.Move(tmp,file);
    }
    public bool Due(ScreenResult r,DateTime now){
        return Day(now)!=Executed && (SignalDay==""||r.Sessions.Count(d=>string.CompareOrdinal(d,SignalDay)>0)>=5);
    }
    public static bool Ready(Quote q,DateTime now){
        return q!=null&&q.Time.Date==now.Date&&q.Price>0&&q.Turnover>0&&(now-q.Time).TotalSeconds>=-5&&(now-q.Time).TotalSeconds<=60;
    }
    public PaperBook Step(ScreenResult r,Dictionary<string,Quote> prices,DateTime now){
        if(!Enabled||!Window(now)||r.Date>=now.Date||r.Run.Date!=now.Date||r.Stocks.Count<15||
            r.Stocks.Count*5<r.Requested.Length*4||r.Sessions==null||r.Sessions.Last()!=Day(r.Date))
            throw new InvalidOperationException("非模拟时段或有效样本低于 80%，本次不调仓。");
        bool due=Due(r,now);
        var leaders=r.Stocks.Take(5).Select(s=>s.Id).ToArray();
        var ids=Lots.Select(p=>p.Id).Concat(due?leaders:new string[0]).Distinct().ToList();
        if(ids.Any(id=>!prices.ContainsKey(id)||!Ready(prices[id],now)))
            throw new InvalidOperationException("报价缺失或超过 60 秒，已保留原组合。");
        var b=new PaperBook{Enabled=true,Cash=Cash,SignalDay=SignalDay,Executed=Executed,Rounds=Rounds,
            Records=new List<string>(Records),LastMark=now.ToString("MM-dd HH:mm:ss")};
        foreach(var lot in Lots)b.Lots.Add(new Holding{Id=lot.Id,Name=lot.Name,Cost=lot.Cost,Units=lot.Units,Mark=(decimal)prices[lot.Id].Price});
        if(!due)return b;
        decimal per=b.Total()/5;
        var target=leaders.ToDictionary(id=>id,id=>Math.Floor(per/(decimal)prices[id].Price/100m)*100m);
        var trades=new List<string>();
        foreach(var id in ids){
            var old=b.Lots.FirstOrDefault(p=>p.Id==id);
            decimal held=old==null?0:old.Units,desired=target.ContainsKey(id)?target[id]:0m;
            decimal price=(decimal)prices[id].Price,delta=desired-held;
            if(delta==0)continue;
            b.Cash-=price*delta;
            if(desired==0)b.Lots.Remove(old);
            else if(old==null)b.Lots.Add(new Holding{Id=id,Name=prices[id].Name,Cost=price,Mark=price,Units=desired});
            else{
                if(delta>0)old.Cost=(held*old.Cost+delta*price)/desired;
                old.Units=desired;
            }
            trades.Add((delta>0?"模拟买入  ":"模拟卖出  ")+prices[id].Name+"  "+id.Substring(2)+"    "+Math.Abs(delta).ToString("0")+" 股    ×    "+price.ToString("F2")+" 元");
        }
        if(b.Cash<0)throw new InvalidOperationException("模拟资金不足。");
        b.Executed=Day(now);b.SignalDay=Day(r.Date);b.Rounds++;
        if(trades.Count==0)trades.Add("目标股数不变，无模拟成交。");
        trades.Insert(0,now.ToString("yyyy-MM-dd HH:mm:ss")+"    ·    第 "+b.Rounds+" 期    ·    排名日期 "+b.SignalDay);
        b.Records=trades.Concat(b.Records).Take(240).ToList();return b;
    }
}
