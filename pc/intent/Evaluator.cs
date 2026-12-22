using System;
using System.Linq;
using System.IO;
using System.Diagnostics;
using System.Threading;
using System.Text;

sealed class Evaluator : IDisposable {
    readonly object gate=new();
    readonly Timer timer;
    long last;
    Process? worker;
    public int Child=>worker?.Id??0;
    public bool Error {get;private set;}
    public Evaluator(){timer=new Timer(_=>{lock(gate){Expire(Environment.TickCount64-last);}},null,1000,1000);}
    public bool Block(string[] lines) {
        lock(gate){
            var decisions=lines.Select(Policy.Decide).ToArray();
            if(decisions.Contains(true))return true;
            for(int i=0;i<lines.Length;i++) {
                if(decisions[i]!=null)continue;
                try {
                    if(worker==null || worker.HasExited){
                        Close();
                        var si=new ProcessStartInfo(Path.Combine(AppContext.BaseDirectory,"TabGuardIntent.exe"),"--score"){
                            UseShellExecute=false,CreateNoWindow=true,RedirectStandardInput=true,RedirectStandardOutput=true,
                            StandardInputEncoding=new UTF8Encoding(false),StandardOutputEncoding=new UTF8Encoding(false)
                        };
                        worker=Process.Start(si)??throw new InvalidOperationException();
                    }
                    last=Environment.TickCount64;
                    worker.StandardInput.WriteLine(Convert.ToBase64String(Encoding.UTF8.GetBytes(lines[i])));
                    var result=worker.StandardOutput.ReadLineAsync().WaitAsync(TimeSpan.FromSeconds(5)).GetAwaiter().GetResult();
                    if(result!="1" && result!="0")throw new InvalidDataException();
                    last=Environment.TickCount64; Error=false;
                    if(result=="1")return true;
                }catch{Error=true;Close();return false;}
            }
            return false;
        }
    }
    public void Expire(long idle){if(idle>=60000)Close();}
    void Close() {
        var p=worker;worker=null;if(p==null)return;
        try{p.StandardInput.Close();if(!p.WaitForExit(1500)&&!p.HasExited)p.Kill();}catch{}finally{p.Dispose();}
    }
    public void Dispose(){timer.Dispose();lock(gate)Close();}
}
