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
        try {
            if(args.Length>0 && args[0].StartsWith("chrome-extension://",StringComparison.Ordinal))
                return Native.Serve(args[0]);
            bool first;
            using(var mutex=new Mutex(true,@"Local\TabGuardRoblox.Tray",out first))
            using(var show=new EventWaitHandle(false,EventResetMode.AutoReset,@"Local\TabGuardRoblox.Show")) {
                if(!first) { show.Set(); return 0; }
                System.Windows.Forms.Application.EnableVisualStyles();
                using(var app=new Tray(show,args.Length==0))
                    System.Windows.Forms.Application.Run(app);
                GC.KeepAlive(mutex);
            }
            return 0;
        } catch(Exception) {
            if(args.Length==0) System.Windows.Forms.MessageBox.Show("Не удалось открыть настройки. Проверьте установку Стража Roblox.");
            return 1;
        }
    }
}
