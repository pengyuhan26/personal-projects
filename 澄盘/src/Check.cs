using System;
using System.Linq;
using System.Net;
class Check {
    static void Main(){
        ServicePointManager.SecurityProtocol=SecurityProtocolType.Tls12;
        var ids=new[]{"sh600519","sz300750","bj920001","sh688981","sz000001","sz002594"};
        foreach(bool alt in new[]{false,true}){
            var m=Market.Fetch(ids,alt);
            foreach(var p in m.Values)Console.WriteLine("{0} {1} {2} {3} {4} {5}",p.Id,p.Name,p.Price,p.Percent,p.Time,p.Turnover);
            if(m.Count!=ids.Length)throw new Exception("incomplete");
        }
        foreach(var k in new[]{"茅台","payh","000001","920001","510300"}) Console.WriteLine(k+" "+string.Join(" ",Market.Search(k).Keys));
        foreach(var code in new[]{"sz300750","bj920001"})foreach(int period in new[]{0,1,2,3})try{
            var s=Market.Chart(code,period);Console.WriteLine("{0} {1} {2} {3} {4} {5}",code,period,s.Date,s.Points.Count,s.Points.Last().Label,s.Points.Last().Price);
        }catch(Exception e){Console.WriteLine(e);}
    }
}
