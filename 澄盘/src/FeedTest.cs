using System;
using System.Linq;
using System.Net;
using System.IO;
class FeedTest {
 static void Main(string[] args){
    try{
      ServicePointManager.SecurityProtocol=SecurityProtocolType.Tls12;
      var d=args[0];Console.WriteLine(WideFeed.Index(d).Last());
      foreach(bool fin in new[]{true,false}){
        var data=WideFeed.Pages(d,fin,s=>{if(s.Contains("0 /"))Console.WriteLine(s);});
        Console.WriteLine(data.Count);
        if(fin)Console.WriteLine(data.Count(x=>WideFeed.Txt(x,"SECUCODE").EndsWith(".SZ")||WideFeed.Txt(x,"SECUCODE").EndsWith(".SH")));
      }
    }catch(Exception e){Console.WriteLine(e);Environment.ExitCode=1;}
 }
}
