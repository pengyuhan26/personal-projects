using System;
using System.Linq;
using System.Collections.Generic;
internal class TrackTest {
    static void Check(bool ok,string text){if(!ok)throw new Exception(text);}
    static void Near(double x,double y){Check(Math.Abs(x-y)<1e-9,x+" != "+y);}
    static void Main(){
        var index=new SortedDictionary<string,double>(StringComparer.Ordinal);
        var prices=new Dictionary<string,double>();
        DateTime t=new DateTime(2026,12,4);
        double[] path={100,110,99,105,90,108,107,106,109,110,120};
        for(int i=0;i<path.Length;i++,t=t.AddDays(1)){
            while(t.DayOfWeek==DayOfWeek.Sunday||t.DayOfWeek==DayOfWeek.Saturday)t=t.AddDays(1);
            var d=t.ToString("yyyy-MM-dd");index.Add(d,100+i);prices.Add(d,path[i]);
        }
        var start=index.Keys.First();
        var outcomes=Tracking.Calculate(start,index,prices);
        Check(outcomes.Select(x=>x.n).SequenceEqual(new[]{1,3,5,10}),"horizons");
        Check(outcomes.First().end=="2026-12-07"&&outcomes.Last().end=="2026-12-18","calendar");
        foreach(var p in outcomes){Near(p.stock,path[p.n]/100-1);Near(p.benchmark,p.n/100.0);}
        Near(outcomes[0].draw,0);Near(outcomes[1].draw,-.1);Near(outcomes.Last().draw,90.0/110-1);
        var sample=new[]{new Observation{results=outcomes},new Observation(),new Observation{results=new List<Outcome>{new Outcome{n=10,stock=-.1,benchmark=.1,draw=-.1}}}};
        var stats=Tracking.Summary(sample,10);
        Check(stats.count==2&&stats.up==1&&stats.beat==1,"counts");
        Near(stats.mean,.05);Near(stats.excess,-.05);Near(stats.worst,90.0/110-1);
        Check(Tracking.Calculate(index.Keys.Last(),index,prices).Count==0,"pending");
        prices.Remove("2026-12-08");
        Check(Tracking.Calculate(start,index,prices).Count==1,"gap");
        prices.Remove(start);
        Check(Tracking.Calculate(start,index,prices).Count==0,"bad starting price");
        Console.WriteLine("PASS: horizons, calendar, benchmark, drawdown, statistics, pending, price gaps");
    }
}
