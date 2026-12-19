using System;
using System.Text;
using System.IO;
using System.Collections;
using System.Collections.Generic;
using System.Linq;
using System.Threading;
using System.Web.Script.Serialization;
using System.Globalization;
using System.Text.RegularExpressions;
using Map=System.Collections.Generic.Dictionary<string,object>;

static class WideFeed {
    internal static readonly string Root=Path.Combine(AppDomain.CurrentDomain.BaseDirectory,"市场数据");
    public static string Txt(Map d,string k){return d.ContainsKey(k)&&d[k]!=null?d[k].ToString():"";}
    public static double N(Map d,string k){
        double x;return double.TryParse(Txt(d,k),NumberStyles.Float,CultureInfo.InvariantCulture,out x)&&!double.IsInfinity(x)?x:double.NaN;
    }
    public static string Date(Map d,string k){string s=Txt(d,k);return s.Length<10?"":s.Substring(0,10);}
    public static IEnumerable<Map> Rows(object o){return ((IEnumerable)o).Cast<Map>();}
    public static JavaScriptSerializer Json(){return new JavaScriptSerializer{MaxJsonLength=16000000};}
    public static void Atomic(string file,string contents){
        Directory.CreateDirectory(Path.GetDirectoryName(file));
        var tmp=file+"."+Guid.NewGuid().ToString("N")+".tmp";
        File.WriteAllText(tmp,contents,new UTF8Encoding(false));
        if(File.Exists(file))File.Replace(tmp,file,null);else File.Move(tmp,file);
    }
    public static object Fetch(string url,string cache=null){
        if(cache!=null&&File.Exists(cache)){
            try{return Json().DeserializeObject(File.ReadAllText(cache));}catch{}
        }
        for(int a=0;;a++){
            try{
                Thread.Sleep(a==0?1150:10000);
                string text=Market.Get(url,true).TrimStart('\uFEFF');
                object data=Json().DeserializeObject(text);
                if(data==null||data is Map&&((Map)data).ContainsKey("data")&&((Map)data)["data"]==null)throw new InvalidDataException();
                if(cache!=null)Atomic(cache,text);
                return data;
            }catch{if(a>=1)throw;}
        }
    }
    public static List<Map> Pages(string day,bool finance,Action<string> note){
        string path=Path.Combine(Root,day);
        string prefix=finance?"业绩":"沪深";
        var all=new List<Map>();int count=0,pages=1;
        for(int i=1;i<=pages;i++){
            note(prefix+"  "+i+" / "+(i==1?"…":pages.ToString()));
            string url=finance?"https://datacenter-web.eastmoney.com/api/data/v1/get?reportName=RPT_LICO_FN_CPD&columns=SECURITY_CODE,SECUCODE,NOTICE_DATE,UPDATE_DATE,REPORTDATE,YSTZ,SJLTZ,MGJYXJJE,WEIGHTAVG_ROE,PARENT_NETPROFIT,TOTAL_OPERATE_INCOME,BOARD_NAME&pageSize=500&pageNumber="+i+"&sortColumns=SECUCODE&sortTypes=-1&filter=%28ISNEW%3D%221%22%29":
                "https://push2.eastmoney.com/api/qt/clist/get?pn="+i+"&pz=100&po=1&np=1&fltt=2&invt=2&fid=f12&fs=m:0+t:6,m:0+t:80,m:1+t:2,m:1+t:23&fields=f2,f3,f5,f6,f8,f9,f10,f12,f14,f20,f23,f24,f25,f26,f62,f100,f124,f109,f160,f161";
            var file=Path.Combine(path,prefix+i+".json");
            var raw=(Map)Fetch(url,file);
            var root=(Map)raw[finance?"result":"data"];
            var batch=Rows(root[finance?"data":"diff"]).ToList();
            int reported=(int)N(root,finance?"count":"total");
            if(i==1){
                count=reported;pages=finance?(int)N(root,"pages"):(int)Math.Ceiling(count/(double)batch.Count);
                if(count<3500||pages>160||pages<1)throw new InvalidDataException("列表规模异常");
            }
            if(count!=reported||batch.Count==0)throw new InvalidDataException("分页面数量变化");
            all.AddRange(batch);
        }
        if(all.Count!=count||all.Select(d=>Txt(d,finance?"SECUCODE":"f12")).Distinct().Count()!=count)throw new InvalidDataException(prefix+"列表不完整或含重复项");
        return all;
    }
    public static List<Map> Backup(string day,Action<string> note){
        string dir=Path.Combine(Root,day);
        var roster=(Map)Fetch("https://www.cninfo.com.cn/new/data/szse_stock.json",Path.Combine(dir,"清单.json"));
        var ids=Rows(roster["stockList"]).Where(v=>Txt(v,"category")=="A股")
            .Select(v=>Txt(v,"code")).Select(c=>(c.StartsWith("6")?"sh":"sz")+c).Where(Market.Valid).Distinct().OrderBy(x=>x).ToArray();
        if(ids.Length<4500)throw new InvalidDataException("代码清单不完整");
        var all=new List<Map>();
        for(int i=0;i<ids.Length;i+=150){
            note("腾讯报价  "+(i/150+1)+" / "+((ids.Length+149)/150));
            var slice=ids.Skip(i).Take(150).ToArray();
            var file=Path.Combine(dir,"报价"+i+".txt");
            string raw;
            if(File.Exists(file))raw=File.ReadAllText(file);
            else{
                Thread.Sleep(900);
                raw=Market.Get("https://qt.gtimg.cn/q="+string.Join(",",slice));
                if(Regex.Matches(raw,"v_").Count<slice.Length*.85)throw new InvalidDataException("批量报价不完整");
                Atomic(file,raw);
            }
            var chunk=new Dictionary<string,Map>();
            foreach(Match m in Regex.Matches(raw,"v_((?:sh|sz)[0-9]{6})=\"([^\"]+)\"")){
                var id=m.Groups[1].Value;var a=m.Groups[2].Value.Split('~');
                DateTime ts;
                if(a.Length<72||!slice.Contains(id)||id.Substring(2)!=a[2]||!DateTime.TryParseExact(a[30],"yyyyMMddHHmmss",CultureInfo.InvariantCulture,DateTimeStyles.None,out ts))continue;
                var row=new Map{{"f12",a[2]},{"f14",a[1]},{"f2",a[3]},{"f3",a[32]},{"f5",a[6]},{"f8",a[38]},{"f10",a[49]},
                    {"f109",a[63]},{"f24",a[71]},{"f124",(ts.AddHours(-8)-new DateTime(1970,1,1)).TotalSeconds},{"amt",a[37]}};
                double money=N(row,"amt")*10000,volume=N(row,"f5"),unit=money/volume/N(row,"f2");
                if(unit>.4&&unit<2.5)volume/=100;
                else if(!(unit>40&&unit<250))volume=double.NaN;
                row["f5"]=volume;row["f6"]=money;chunk[id]=row;
            }
            foreach(var id in slice)all.Add(chunk.ContainsKey(id)?chunk[id]:new Map{{"f12",id.Substring(2)}});
        }
        return all;
    }
    public static SortedDictionary<string,double> Index(string target){
        var file=Path.Combine(Root,target,"沪深300.json");
        var data=new SortedDictionary<string,double>();
        foreach(var bar in Rows(Fetch("https://quotes.sina.cn/cn/api/json_v2.php/CN_MarketDataService.getKLineData?symbol=sh000300&scale=240&ma=no&datalen=250",file))){
            string day=Date(bar,"day");
            if(day!=""&&string.CompareOrdinal(day,target)<=0&&N(bar,"close")>0)data[day]=N(bar,"close");
        }
        if(data.Count<201||data.Last().Key!=target){
            if(File.Exists(file))File.Move(file,file+"."+DateTime.UtcNow.Ticks+".old");
            throw new InvalidDataException("沪深300尚未更新至目标日");
        }
        return data;
    }
}
