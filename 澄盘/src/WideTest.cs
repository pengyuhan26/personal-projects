using System;
using System.Net;
class WideTest {
    static int Main(string[] args){
        try{
            ServicePointManager.SecurityProtocol=SecurityProtocolType.Tls12;
            System.Threading.Thread.CurrentThread.CurrentCulture=System.Globalization.CultureInfo.InvariantCulture;
            var w=Wide.Build(args[0],s=>{if(s.Contains("0 /")||!s.Contains("/"))Console.WriteLine(s);});
            Console.WriteLine("{0} {1} {2} {3} {4} {5} {6}",w.source,w.total,w.valid,w.matched,w.eligible,w.aligned,w.newsCount);
            return 0;
        }catch(Exception ex){Console.WriteLine(ex.ToString());return 1;}
    }
}
