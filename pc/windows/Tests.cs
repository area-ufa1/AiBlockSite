using System;
using System.IO;
using System.Linq;

class Tests {
    static int n;
    public static void Assert(bool ok, string name) {
        n++;
        if (!ok) throw new Exception("FAIL: " + name);
    }
    const string Line="2026-01-01T00:00:00.000Z,22.123456,00ab,6 [FLog::";
    const string Join=Line+"Output] ! Joining game '11111111-1111-1111-1111-111111111111' place 999 at 127.0.0.1";
    const string Report=Line+"GameJoinLoadTime] Report game_join_loadtime: placeid:999, join_time:0.10, universeid:123, ";
    const string Exit=Line+"SingleSurfaceApp] leaveUGCGameInternal";
    public static void Main(string[] args) {
        // Isolated acceptance check. Only the specific, confirmed test session may be denied.
        if (args.Length==4 && args[0]=="--deny-test") {
            using(var p=new Player(System.Diagnostics.Process.GetProcessById(int.Parse(args[1])))) {
                p.Read();
                int rev=p.State.Revision;
                Assert(p.State.Universe==args[2] && p.State.Place==args[3] && !p.State.Invalid,"own test session");
                string result="";
                for(int i=0;i<22 && p.Alive;i++) {
                    try {
                        string next=p.Enforce(()=>new Settings { Enabled=p.State.Revision==rev });
                        if(result!=next) Console.WriteLine(result=next);
                    } catch(Exception) { if(p.Alive) throw; }
                    System.Threading.Thread.Sleep(250);
                }
                Console.WriteLine("Exited: "+!p.Alive);
            }
            return;
        }
        var c=new Settings();
        c.Enabled=true;
        c.Add("123","999");
        Assert(!Settings.Id("0") && !Settings.Id("123\n") && !Settings.Id("1.2") && Settings.Id("123"),"strict IDs");
        c.Requested=100;
        Assert(!c.CanEdit(1200099) && c.CanEdit(1200100) && !c.CanEdit(1500100),"20/5 boundaries");
        var s=new JoinState();
        Assert(!s.Block(c,1000000),"menu");
        s.Feed(Join,0); s.Feed(Join,4000);
        Assert(!s.Block(c,4999) && s.Block(c,5000),"bounded grace");
        s.Feed(Report,5001); Assert(!s.Block(c,6000),"confirmed");
        s.Feed(Report.Replace("999","111"),6100); Assert(!s.Block(c,20000),"place transfer");
        s.Feed(Report.Replace("123, ","1234, "),6200); Assert(s.Block(c,6200),"other universe");
        s.Feed(Exit,6500); Assert(!s.Block(c,20000),"exit");
        s.Feed("user text "+Report,7000); Assert(s.Universe==null,"untrusted");
        s.Feed(Join,8000); s.Feed(Exit,8200); Assert(!s.Block(c,14000),"cancel stale");
        s.Feed(Join,15000); s.Feed(Report.Replace("999","888"),15100);
        Assert(s.Block(c,20100),"conflicting IDs");
        Assert(!Player.ValidPath(@"C:\elsewhere\RobloxPlayerBeta.exe") && !Player.ValidPath(@"C:\RobloxStudioBeta.exe"),"foreign paths");
        Assert(!Player.ValidPath(Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),
            @"Roblox\Versions\version-abcd\RobloxStudioBeta.exe")),"studio");
        string file=Path.Combine(Path.GetTempPath(),Guid.NewGuid()+".json");
        try {
            Native.Save(c,file);
            var restored=Native.Load(file);
            Assert(!restored.CanEdit(200) && restored.CanEdit(1200100),"persist");
            using(var ms=new MemoryStream()) {
                Native.Write(ms,restored);
                var message=ms.ToArray();
                string json=System.Text.Encoding.UTF8.GetString(message,4,message.Length-4);
                Assert(BitConverter.ToInt32(message,0)==message.Length-4 && json.Contains("\"999\"") && !json.Contains("Requested"),"snapshot");
            }
            restored.Requested=0;
            Native.Save(restored,file);
            Assert(!Native.Load(file).CanEdit(1200100),"cancel");
        } finally { File.Delete(file); }
        Console.WriteLine("PASS " + n + " assertions");
    }
}
