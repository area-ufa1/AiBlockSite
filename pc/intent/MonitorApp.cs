using System;
using System.Diagnostics;
using System.Drawing;
using System.Linq;
using System.Security.Cryptography;
using System.Text;
using System.Threading;
using System.Threading.Tasks;
using System.Windows.Forms;

sealed class Cover : Form {
    internal Cover() {
        FormBorderStyle=FormBorderStyle.None;
        ShowInTaskbar=false;StartPosition=FormStartPosition.Manual;
        TopMost=true;BackColor=Color.FromArgb(18,39,52);
        Controls.Add(new Label {Text="Страж вкладок\n\nПросмотр канала остановлен.\nВыберите другой чат.",ForeColor=Color.White,
            Font=new Font("Segoe UI",14),TextAlign=ContentAlignment.MiddleCenter,Dock=DockStyle.Fill});
    }
    protected override bool ShowWithoutActivation=>true;
    protected override CreateParams CreateParams {get {var p=base.CreateParams;p.ExStyle|=0x08000000;return p;}}
    public void Place(System.Windows.Rect r) {
        Bounds=Rectangle.FromLTRB((int)r.Left,(int)r.Top,(int)r.Right,(int)r.Bottom);
        if(!Visible)Show();
    }
}
sealed class MonitorApp : ApplicationContext {
    readonly System.Windows.Forms.Timer tick=new(){Interval=750};
    readonly System.Windows.Forms.Timer focus=new(){Interval=120};
    readonly System.Windows.Forms.Timer search=new(){Interval=120};
    bool checkingSearch;
    readonly Cover cover=new();
    readonly NotifyIcon icon=new(){Icon=SystemIcons.Shield,Text="Страж · локальный фильтр"};
    static readonly string Account=System.Security.Principal.WindowsIdentity.GetCurrent().User!.Value;
    readonly EventWaitHandle exit=new(false,EventResetMode.AutoReset,@"Local\TabGuardIntent.Exit."+Account);
    readonly EventWaitHandle verified=new(false,EventResetMode.ManualReset,@"Local\TabGuardIntent.Verified."+Account);
    readonly Evaluator evaluator=new();
    readonly CancellationTokenSource stop=new();
    readonly bool trial;
    IntPtr covered;
    bool busy,disposed;
    string? fingerprint;
    bool denied;
    long demoUntil,retryAt;
    static string Signature(ChannelUI.Frame f)=>Convert.ToHexString(SHA256.HashData(Encoding.UTF8.GetBytes(string.Join('\0',f.Lines.Prepend(f.Title)))));
    public MonitorApp(bool demo) {
        trial=demo;
        if(!trial){
            _=Task.Run(()=>Bridge.Serve(evaluator,stop.Token));
            icon.Visible=true;
            // Independent of potentially slow inference on public posts.
            search.Tick+=async (_,_)=>{
                if(checkingSearch||disposed)return;
                checkingSearch=true;
                try{
                    if(await Task.Run(TelegramSearch.Check) && !disposed)
                        icon.ShowBalloonTip(1800,"Страж вкладок","Поиск канала остановлен.",ToolTipIcon.Info);
                }catch(System.Windows.Automation.ElementNotAvailableException){}
                 catch(System.Runtime.InteropServices.COMException){}
                 catch(System.Windows.Automation.ElementNotEnabledException){}
                 catch(TimeoutException){}
                 catch(InvalidOperationException){}
                 catch(ArgumentException){}
                 catch(System.ComponentModel.Win32Exception){}
                 catch(UnauthorizedAccessException){}
                finally{checkingSearch=false;}
            };
            search.Start();
            icon.DoubleClick+=(s,e)=>icon.ShowBalloonTip(4500,"Страж вкладок",icon.Text+"\nПроверяются поиск и подтверждённые каналы.",ToolTipIcon.Info);
        }
        tick.Tick+=async (_,_)=>await Update();
        focus.Tick+=(_,_)=>{
            if(!trial && exit.WaitOne(0)){ExitThread();return;}
            if(cover.Visible && ChannelUI.GetForegroundWindow()!=covered)cover.Hide();
            if(trial && Environment.TickCount64>demoUntil)ExitThread();
        };
        demoUntil=Environment.TickCount64+15000;
        focus.Start();tick.Start();
    }
    async Task Update() {
        if(busy)return;
        busy=true;
        try{
            var handle=ChannelUI.GetForegroundWindow();
            var capture=await Task.Run(ChannelUI.Capture);
            if(disposed)return;
            if(capture==null||handle!=ChannelUI.GetForegroundWindow()){
                cover.Hide(); fingerprint=null;
                icon.Text="Страж · ожидание канала";return;
            }
            string key=Signature(capture);
            if(key!=fingerprint || (retryAt!=0 && Environment.TickCount64>=retryAt)){
                cover.Hide(); denied=false; fingerprint=null;
                var (block,ready)=await Task.Run(()=>evaluator.EvaluateTelegram(capture.Title,capture.Lines));
                if(disposed)return;
                retryAt=ready?0:Environment.TickCount64+30000;
                if(block||trial){
                    // Never act on an old verdict after a scroll, navigation or switch.
                    var fresh=await Task.Run(ChannelUI.Capture);
                    if(disposed)return;
                    if(fresh==null||Signature(fresh)!=key||handle!=ChannelUI.GetForegroundWindow()){
                        cover.Hide();return;
                    }
                    capture=fresh;
                }
                denied=block||trial;
                fingerprint=key;
                if(trial)Console.WriteLine("Live confirmed channel; normal block="+block);
            }
            if(denied && handle==ChannelUI.GetForegroundWindow()){
                covered=handle;cover.Place(capture.Area);
                icon.Text="Страж · лента закрыта";
                if(trial){
                    Console.WriteLine("Test cover visible="+cover.Visible+" bounds_ok="+(cover.Bounds.Width>100&&cover.Bounds.Height>100));
                    tick.Stop();demoUntil=Environment.TickCount64+2500;
                }
            }else{
                cover.Hide();icon.Text=retryAt==0?"Страж · разрешённый канал":"Страж · доступны только правила";
            }
        }catch{if(!disposed){cover.Hide();icon.Text="Страж · канал не подтверждён";}}
        finally{busy=false;}
    }
    protected override void Dispose(bool disposing) {
        if(disposing && !disposed){
            disposed=true;
            stop.Cancel();tick.Dispose();focus.Dispose();search.Dispose();cover.Dispose();icon.Visible=false;icon.Dispose();
            exit.Dispose();verified.Dispose();evaluator.Dispose();stop.Dispose();
        }
        base.Dispose(disposing);
    }
}
