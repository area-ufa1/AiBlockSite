using System;
using System.Diagnostics;
using System.Threading;

class Program {
    [STAThread]
    public static int Main(string[] args) {
        if (args.Length==3 && args[0]=="--probe") {
            var c=new Settings { Enabled=true };
            c.Add(args[1],args[2]);
            foreach(var p in Process.GetProcessesByName("RobloxPlayerBeta")) {
                try {
                    using(var pl=new Player(p)) {
                        pl.Read();
                        Console.WriteLine("pid={0} bound events={1} joined={2} universeMatch={3} placeMatch={4} blocked={5} invalid={6}",
                            pl.Id,pl.State.Revision,pl.State.Place!=null,pl.State.Universe==args[1],pl.State.Place==args[2],
                            pl.State.Block(c,Player.Clock.ElapsedMilliseconds),pl.State.Invalid);
                    }
                } catch(Exception ex) { Console.WriteLine("pid={0} {1} {2}",p.Id,ex.GetType().Name,ex is InvalidOperationException?ex.Message:ex.HResult.ToString()); }
            }
            return 0;
        }
        return 1;
    }
}
