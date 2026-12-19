using System;
using System.Linq;
using System.Net;
using System.Threading;
using System.Collections.Generic;

class RankTest {
    static void Assert(bool b,string name){if(!b){Console.WriteLine("Failed: "+name);Environment.Exit(1);}}
    static ScreenResult Sim(bool disturb){
        var rng=new Random(355);
        var result=new ScreenResult{Stocks=new List<Candidate>()};
        for(int i=0;i<25;i++){
            double p=100;
            var prices=Enumerable.Range(0,201).Select(t=>p*=1+.01*(rng.NextDouble()-.5)+(i-12)*.0001+(disturb&&t>145?.004*(i%3):0)).ToArray();
            result.Stocks.Add(new Candidate{Id=i.ToString(),Prices=prices});
        }
        Ranking.Train(result,Enumerable.Range(0,201).Select(t=>t.ToString()).ToArray());return result;
    }
    static void Main(string[] args){
        ServicePointManager.SecurityProtocol=SecurityProtocolType.Tls12;
        var flat=Ranking.Features(Enumerable.Repeat(10.0,201).ToArray(),200);
        Assert(flat.All(v=>Math.Abs(v)<1e-10),"flat");
        var sample=Ranking.Pool(new string[0]);
        Assert(sample.Length==60,"wrong pool size");
        var a=Sim(false);var b=Sim(true);
        Assert(a.Checks.Count==12&&a.Checks[0].Excess==b.Checks[0].Excess&&a.Checks.Last().Excess!=b.Checks.Last().Excess,"future leakage");
        Console.WriteLine("Best "+a.Stocks[0].Id+" Samples "+a.Samples);
        Assert(a.Stocks.Take(5).Average(s=>int.Parse(s.Id))>16&&a.Samples==700,"learning");
        Console.WriteLine("Model checks OK");
        if(args.Length==0)return;
        var report=Ranking.Scan(sample,CancellationToken.None,(i,n)=>{if(i%10==0)Console.WriteLine(i);});
        Console.WriteLine("{0:yyyy-MM-dd} n={1} train={2} tests={3}",report.Date,report.Stocks.Count,report.Samples,report.Checks.Count);
        foreach(var v in report.Skipped)Console.WriteLine(v);
        Assert(report.Stocks.All(v=>Math.Abs(v.Signal-v.Contributions.Sum())<1e-10),"attribution");
        Assert(report.Stocks.Count+report.Skipped.Count==60,"coverage");
    }
}
