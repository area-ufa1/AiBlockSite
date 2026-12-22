using System;
using System.IO;
using System.Text;
using System.Linq;
using System.Threading;
using System.Web.Script.Serialization;

static class Native {
    public static readonly string Folder=AppDomain.CurrentDomain.BaseDirectory;
    public static readonly string FileName=Path.Combine(Folder,"rules.json");
    public static void Save(Settings rules,string path) {
        string temp=path+"."+Guid.NewGuid();
        try {
            File.WriteAllText(temp,new JavaScriptSerializer().Serialize(rules));
            if(File.Exists(path)) File.Replace(temp,path,null);
            else File.Move(temp,path);
        } finally { if(File.Exists(temp)) File.Delete(temp); }
    }
    public static Settings Load(string path) {
        using(var f=File.Open(path,FileMode.Open,FileAccess.Read,FileShare.ReadWrite|FileShare.Delete))
        using(var reader=new StreamReader(f)) {
            string raw=reader.ReadToEnd();
            var j=new JavaScriptSerializer();
            var fields=j.DeserializeObject(raw) as System.Collections.Generic.Dictionary<string,object>;
            if(fields==null || !(fields["Enabled"] is bool) || !fields.ContainsKey("Places") || !fields.ContainsKey("Requested"))
                throw new InvalidDataException();
            var c=j.Deserialize<Settings>(raw);
            if(c.Places==null || c.Places.Any(pair=>!Settings.Id(pair.Key)||!Settings.Id(pair.Value)))
                throw new InvalidDataException();
            return c;
        }
    }
    public static void Write(Stream output,Settings c) {
        var bytes=Encoding.UTF8.GetBytes(new JavaScriptSerializer().Serialize(new {
            version=1,enabled=c.Enabled,places=c.Places.Keys.ToArray(),bindings=c.Places,emptyConfirmed=c.Places.Count==0
        }));
        var w=new BinaryWriter(output);
        w.Write(bytes.Length); w.Write(bytes); w.Flush();
    }
    public static int Serve(string origin) {
        if(origin!="chrome-extension://"+File.ReadAllText(Path.Combine(Folder,"extension.id")).Trim()+"/") return 2;
        // Output only. A disconnect or any input ends the session.
        var end=new ManualResetEvent(false);
        var t=new Thread(delegate() { try { Console.OpenStandardInput().ReadByte(); } finally { end.Set(); } });
        t.IsBackground=true; t.Start();
        using(var output=Console.OpenStandardOutput()) {
            string previous=null;
            do {
                var c=Load(FileName);
                string value=new JavaScriptSerializer().Serialize(c);
                if(value!=previous) Write(output,c);
                previous=value;
            } while(!end.WaitOne(1000) && !File.Exists(Path.Combine(Folder,"removing")));
        }
        return 0;
    }
}
