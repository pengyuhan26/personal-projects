using System;
using System.IO;
using System.Collections.Generic;
using System.Linq;
class PaperTest {
 static void Check(bool ok,string name){
    Console.WriteLine(name+(ok?" OK":" FAIL"));if(!ok)Environment.Exit(1);
 }
 static void Main(){
    try{
    DateTime d=new DateTime(2026,12,18,10,0,0);
    var ids=Ranking.Universe.Take(20).ToArray();
    var r=new ScreenResult{Requested=ids,Run=d,Date=d.Date.AddDays(-1),Sessions=new[]{"2026-12-17"},Stocks=ids.Select(i=>new Candidate{Id=i}).ToList()};
    var prices=ids.ToDictionary(x=>x,x=>new Quote{Price=10,Time=d,Turnover=2000,Id=x,Name="test"});
    var start=new PaperBook{Enabled=true};
    var b=start.Step(r,prices,d);
    Check(b.Total()==100000&&b.Cash==0&&b.Lots.Count==5&&b.Rounds==1&&start.Rounds==0,"first");
    string path=Path.Combine(AppDomain.CurrentDomain.BaseDirectory,"test-book.json");
    b.Save(path);b=PaperBook.Read(path);b=b.Step(r,prices,d);
    Check(b.Lots.Count==5&&b.Rounds==1&&b.Records.Count==6,"restart");
    var t=d.AddDays(7);
    r.Run=t;r.Date=d.Date.AddDays(6);r.Sessions=new[]{"2026-12-21","2026-12-22","2026-12-23","2026-12-24"};
    Check(!b.Due(r,t),"not due");r.Sessions=new[]{"2026-12-18","2026-12-21","2026-12-22","2026-12-23","2026-12-24"};
    Check(b.Due(r,t),"fifth");
    r.Stocks.Reverse();
    bool stale=false;try{b.Step(r,prices,t);}catch(InvalidOperationException){stale=true;}Check(stale&&b.Rounds==1,"stale");
    foreach(var p in prices.Values)p.Time=t;
    prices[ids[0]].Price=12;
    var b2=b.Step(r,prices,t);
    Check(b2.Total()==104000&&b2.Rounds==2&&b2.Lots.All(l=>!ids.Take(5).Contains(l.Id))&&b2.Records.Count==17,"sell buy");
    bool closed=false;try{b2.Step(r,prices,t.AddHours(2));}catch(InvalidOperationException){closed=true;}
    Check(closed,"lunch");
    var s=Statement.Parse("证券代码,证券名称,持仓数量,成本价,最新价\n000001,示例,\"2,000\",12,11.5");
    Check(s.Count==1&&s.First().Gain==-1000m,"CSV");
    var tsv=Statement.Parse("代码\t股份余额\t成本价\t市价\n600519.SH\t100\t1288.22\t1250");
    Check(tsv.First().Id=="sh600519","TSV");
    bool duplicate=false;try{Statement.Parse("代码,数量,成本价,最新价\n000001,20,1,1\n000001,20,1,1");}catch(FormatException){duplicate=true;}
    Check(duplicate,"duplicate");
    }catch(Exception e){Console.WriteLine(e);Environment.Exit(1);}
 }
}
