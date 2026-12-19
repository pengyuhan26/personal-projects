using System;
using System.Collections.Generic;
using System.Linq;
using System.Threading;
using System.Threading.Tasks;
using System.Globalization;

internal sealed class Candidate {
    public string Id, Name;
    public double[] Prices, Features, Contributions;
    public double Signal;
    public int Rank;
}
internal sealed class Review {
    public string From, To;
    public double Leaders, Pool;
    public double Excess {get{return Leaders-Pool;}}
}
internal sealed class ScreenResult {
    public string[] Sessions;
    public DateTime Date, Run;
    public string[] Requested;
    public List<Candidate> Stocks;
    public List<Review> Checks=new List<Review>();
    public Dictionary<string,string> Skipped=new Dictionary<string,string>();
    public int Samples;
    public double MedianVol;
}
internal static class Ranking {
    // This is a fixed research sample, not an index membership history.
    public static readonly string[] Universe=(
        "sh600036 sh601398 sh601318 sh601166 sh600030 sz000001 sh601688 sh600919 sh601601 sh601288 "+
        "sh600519 sz000858 sh600887 sz000333 sz000651 sh600690 sz002714 sz002352 sh603288 sz000895 "+
        "sz300750 sz002594 sh601012 sz300274 sz002460 sh600900 sh600089 sh601899 sh600028 sh601088 "+
        "sh688981 sh603501 sz002475 sz000725 sh600938 sz002415 sz000063 sz300308 sh600050 sh600941 "+
        "sh600276 sz300760 sz300015 sh603259 sz000538 sh600196 sh600436 sh600161 sz002007 sz300122 "+
        "sh600031 sh601100 sh601766 sh601390 sh600009 sh601006 sh600019 sh600309 sz002371 sh601633"
    ).Split(' ');
    public static readonly string[] Factors={"单日涨跌","5 日涨跌","20 日涨跌","60 日涨跌","20 日波动","20 日回撤","偏离 20 日线","20 日上涨天数占比"};
    const int Length=201, Horizon=5, Dim=8;
    static double Clamp(double v,double bound){return Math.Max(-bound,Math.Min(v,bound));}
    internal static double[] Features(double[] a,int t){
        double sum=0,sq=0,mean=0,peak=a[t-20],dd=0,up=0;
        for(int j=t-19;j<=t;j++){
            double r=a[j]/a[j-1]-1;sum+=r;sq+=r*r;mean+=a[j];
            peak=Math.Max(peak,a[j]);dd=Math.Min(dd,a[j]/peak-1);
            if(r>0)up++;
        }
        return new[]{a[t]/a[t-1]-1,a[t]/a[t-5]-1,a[t]/a[t-20]-1,a[t]/a[t-60]-1,
            Math.Sqrt(Math.Max(0,(sq-sum*sum/20)/19)),dd,a[t]/(mean/20)-1,up/20};
    }
    sealed class Snapshot {
        public double[][] Raw, Z;
        public double[] Returns;
        public double Average;
        public Snapshot(List<Candidate> stocks,int t){
            Raw=stocks.Select(s=>Features(s.Prices,t)).ToArray();
            Z=Raw.Select(v=>(double[])v.Clone()).ToArray();
            for(int j=0;j<Dim;j++){
                double mu=Raw.Average(v=>v[j]);
                double sd=Math.Sqrt(Raw.Average(v=>(v[j]-mu)*(v[j]-mu)));
                foreach(var row in Z)row[j]=sd<1e-9?0:Clamp((row[j]-mu)/sd,3);
                double shift=Z.Average(v=>v[j]);
                foreach(var row in Z)row[j]-=shift;
            }
            if(t+Horizon<Length){
                Returns=stocks.Select(s=>s.Prices[t+Horizon]/s.Prices[t]-1).ToArray();
                Average=Returns.Average();
            }
        }
    }
    sealed class Ridge {
        double[,] gram=new double[Dim,Dim+1];
        public int Count;
        public void Learn(Snapshot snap){
            for(int i=0;i<snap.Z.Length;i++){
                var z=snap.Z[i];
                double target=Clamp(snap.Returns[i]-snap.Average,.20);
                for(int j=0;j<Dim;j++){
                    for(int k=0;k<Dim;k++)gram[j,k]+=z[j]*z[k];
                    gram[j,Dim]+=z[j]*target;
                }
                Count++;
            }
        }
        public double[] Fit(){
            var a=(double[,])gram.Clone();
            // Positive ridge penalty keeps the system positive definite even for constant factors.
            for(int i=0;i<Dim;i++)a[i,i]+=Count*.15;
            for(int i=0;i<Dim;i++){
                double scale=a[i,i];
                for(int j=i;j<=Dim;j++)a[i,j]/=scale;
                for(int k=0;k<Dim;k++)if(k!=i){
                    double factor=a[k,i];
                    for(int j=i;j<=Dim;j++)a[k,j]-=factor*a[i,j];
                }
            }
            return Enumerable.Range(0,Dim).Select(i=>a[i,Dim]).ToArray();
        }
    }
    static double[] Terms(double[] x,double[] beta){return x.Select((v,i)=>v*beta[i]).ToArray();}
    internal static void Train(ScreenResult result,string[] dates){
        var stocks=result.Stocks;
        var model=new Ridge();
        // Advance five sessions at a time. Score before adding the as-yet-unseen forward return.
        for(int t=60;t<Length;t+=Horizon){
            var snap=new Snapshot(stocks,t);
            if(t>=140){
                double[] beta=model.Fit();
                var scores=snap.Z.Select(z=>Terms(z,beta)).ToArray();
                if(t+Horizon<Length){
                    var leaders=Enumerable.Range(0,stocks.Count).OrderByDescending(i=>scores[i].Sum()).ThenBy(i=>stocks[i].Id).Take(5);
                    result.Checks.Add(new Review{From=dates[t],To=dates[t+Horizon],Pool=snap.Average,Leaders=leaders.Average(i=>snap.Returns[i])});
                }else{
                    for(int i=0;i<stocks.Count;i++){
                        stocks[i].Features=snap.Raw[i];stocks[i].Contributions=scores[i];stocks[i].Signal=scores[i].Sum();
                    }
                }
            }
            if(snap.Returns!=null)model.Learn(snap);
        }
        result.Samples=model.Count;
        result.Stocks=stocks.OrderByDescending(s=>s.Signal).ThenBy(s=>s.Id).ToList();
        int n=0;foreach(var stock in result.Stocks)stock.Rank=++n;
        result.MedianVol=stocks.Select(s=>s.Features[4]).OrderBy(x=>x).ElementAt(stocks.Count/2);
    }
    public static string[] Pool(IEnumerable<string> watch){return Universe.Concat(watch).Where(Market.Valid).Distinct().OrderBy(x=>x).ToArray();}
    public static ScreenResult Scan(string[] ids,CancellationToken token,Action<int,int> progress,bool diagnostic=false){
        var report=new ScreenResult{Run=Market.Now,Requested=ids,Stocks=new List<Candidate>()};
        var quotes=new Dictionary<string,Quote>();
        for(int i=0;i<ids.Length;i+=55){
            token.ThrowIfCancellationRequested();
            foreach(var p in Market.Quotes(ids.Skip(i).Take(55).ToArray()))quotes[p.Key]=p.Value;
        }
        if(quotes.Count<15)throw new InvalidOperationException("可用报价不足 15 只，请检查网络后重新分析。");
        var today=report.Run.Date;
        var through=report.Run.Hour<16?today.AddDays(-1):today;
        while(through.DayOfWeek==DayOfWeek.Saturday||through.DayOfWeek==DayOfWeek.Sunday)through=through.AddDays(-1);
        var cutoff=through.ToString("yyyy-MM-dd",CultureInfo.InvariantCulture);
        var data=new Dictionary<string,StockPoint[]>();
        string firstError=null;
        int done=0;
        var gate=new object();DateTime nextRequest=DateTime.MinValue;
        Action throttle=()=>{
            lock(gate){
                var wait=nextRequest-DateTime.UtcNow;
                if(wait.TotalMilliseconds>0)token.WaitHandle.WaitOne(wait);
                token.ThrowIfCancellationRequested();
                nextRequest=DateTime.UtcNow.AddMilliseconds(500);
            }
        };
        var options=new ParallelOptions{MaxDegreeOfParallelism=2,CancellationToken=token};
        Parallel.ForEach(ids,options,id=>{
            string reason=null;Quote q;StockPoint[] bars=null;
            if(!quotes.TryGetValue(id,out q))reason="缺少报价";
            else if(q.Name.ToUpperInvariant().Contains("ST")||q.Name.Contains("退"))reason="风险标记";
            else if(!q.Comparable||q.Turnover<=0)reason="无有效成交";
            else try{
                bars=Market.TrainingBars(id,cutoff,throttle);
                if(bars.Length<Length)reason="不足 201 根日线";
                else{
                    bars=bars.Skip(bars.Length-Length).ToArray();
                    for(int i=0;i<Length;i++){
                        DateTime d;
                        if(!DateTime.TryParseExact(bars[i].Label,"yyyy-MM-dd",CultureInfo.InvariantCulture,DateTimeStyles.None,out d)||
                            (i>0&&(string.CompareOrdinal(bars[i-1].Label,bars[i].Label)>=0||Math.Abs(bars[i].Price/bars[i-1].Price-1)>.36))){
                            reason="日线异常";break;
                        }
                    }
                }
            }catch(Exception ex){if(ex is OperationCanceledException)throw;reason="日线请求失败";Interlocked.CompareExchange(ref firstError,ex.ToString(),null);}
            lock(data){
                if(reason!=null)report.Skipped[id]=(q==null?id.Substring(2):q.Name)+" · "+reason;else data[id]=bars;
                progress(++done,ids.Length);
            }
        });
        token.ThrowIfCancellationRequested();
        if(diagnostic)System.IO.File.WriteAllLines("coverage.txt",new[]{"quotes="+quotes.Count+" bars="+data.Count,firstError??""}.Concat(report.Skipped.Select(k=>k.Key+" "+k.Value)));
        var calendar=data.Values.GroupBy(b=>string.Join("|",b.Select(p=>p.Label))).OrderByDescending(g=>g.Count()).ThenByDescending(g=>g.Key).FirstOrDefault();
        if(calendar==null||calendar.Count()<15)throw new InvalidOperationException("能对齐 201 个交易日的股票不足 15 只，请稍后再试。");
        var dates=calendar.Key.Split('|');
        report.Sessions=dates;
        report.Date=DateTime.ParseExact(dates.Last(),"yyyy-MM-dd",CultureInfo.InvariantCulture);
        if((today-report.Date).Days>12)throw new InvalidOperationException("行情源返回的日线过旧，本次未生成排名。");
        foreach(var id in data.Keys.OrderBy(x=>x)){
            var q=quotes[id];var bars=data[id];
            if(!bars.Select(p=>p.Label).SequenceEqual(dates)||q.Time.Date<report.Date){
                report.Skipped[id]=q.Name+" · 交易日不齐";continue;
            }
            report.Stocks.Add(new Candidate{Id=id,Name=q.Name,Prices=bars.Select(b=>b.Price).ToArray()});
        }
        if(report.Stocks.Count<15)throw new InvalidOperationException("有效样本不足 15 只，本次未生成排名。");
        Train(report,dates);
        if(report.Stocks.First().Signal-report.Stocks.Last().Signal<1e-9)throw new InvalidOperationException("本期模型无法区分股票，暂不排名。");
        return report;
    }
}
