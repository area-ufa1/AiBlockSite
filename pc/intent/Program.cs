using System;
using System.Text;
internal static class Program {
    [STAThread]
    static int Main(string[] args) {
        if(args is ["--desktop"] or ["--demo"]) {
            bool trial=args[0]=="--demo";
            using var single=new System.Threading.Mutex(true,@"Local\"+Bridge.Name+(trial?"-trial":""),out var created);
            if(!created)return 0;
            System.Windows.Forms.Application.SetHighDpiMode(System.Windows.Forms.HighDpiMode.PerMonitorV2);
            System.Windows.Forms.Application.EnableVisualStyles();
            var app=new MonitorApp(trial);
            System.Windows.Forms.Application.Run(app);
            if(trial)Console.WriteLine("Test cover disposed");
            return 0;
        }
        if(args.Length>0 && args[0].StartsWith("chrome-extension://",StringComparison.Ordinal)){
            try{return Bridge.Native(args[0]).GetAwaiter().GetResult();}catch{return 5;}
        }
        if(args is ["--inspect"]) {
            var root=ChannelUI.Root();
            if(root==null) Console.WriteLine("Telegram not foreground"); else ChannelUI.Inspect(root);
            return 0;
        }
        if(args is ["--test"]) { Checks.Run(); return 0; }
        if(args is ["--score"]) {
            using var model=new Model();
            while(Console.ReadLine() is string line) {
                var text=Encoding.UTF8.GetString(Convert.FromBase64String(line));
                Console.WriteLine(model.Score(text)>=0.70?"1":"0");
            }
            return 0;
        }
        return 1;
    }
}
