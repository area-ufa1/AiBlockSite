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
    readonly string executable;
    public Evaluator(string name="TabGuardIntent.exe"){executable=Path.Combine(AppContext.BaseDirectory,name);timer=new Timer(_=>{lock(gate){Expire(Environment.TickCount64-last);}},null,1000,1000);}
    public bool Block(string[] lines)=>Evaluate(lines).block;
    internal (bool block,bool ready) EvaluateTelegram(string title,string[] lines) {
        var candidates=new System.Collections.Generic.List<string>();
        for(int i=-1;i<lines.Length;i++) {
            string input=i<0?title:lines[i];
            if(input.Length==0)continue;
            var decision=TelegramIntent.Decide(input,i<0,out string text);
            if(decision==true)return (true,true);
            if(decision==null)candidates.Add(text);
        }
        return Score(candidates.Distinct().ToArray());
    }
    public (bool block,bool ready) Evaluate(string[] lines) {
        var decisions=lines.Select(Policy.Decide).ToArray();
        if(decisions.Contains(true))return (true,true);
        return Score(lines.Where((_,i)=>decisions[i]==null).ToArray());
    }
    (bool block,bool ready) Score(string[] lines) {
        lock(gate){
            for(int i=0;i<lines.Length;i++) {
                try {
                    if(worker==null || worker.HasExited){
                        Close();
                        var si=new ProcessStartInfo(executable,"--score"){
                            UseShellExecute=false,CreateNoWindow=true,RedirectStandardInput=true,RedirectStandardOutput=true,
                            StandardInputEncoding=new UTF8Encoding(false),StandardOutputEncoding=new UTF8Encoding(false)
                        };
                        worker=Process.Start(si)??throw new InvalidOperationException();
                    }
                    last=Environment.TickCount64;
                    worker.StandardInput.WriteLine(Convert.ToBase64String(Encoding.UTF8.GetBytes(lines[i])));
                    var result=worker.StandardOutput.ReadLineAsync().WaitAsync(TimeSpan.FromSeconds(5)).GetAwaiter().GetResult();
                    if(result!="1" && result!="0")throw new InvalidDataException();
                    last=Environment.TickCount64;
                    if(result=="1")return (true,true);
                }catch{Close();return (false,false);}
            }
            return (false,true);
        }
    }
    public void Expire(long idle){if(idle>=60000)Close();}
    void Close() {
        var p=worker;worker=null;if(p==null)return;
        try{p.StandardInput.Close();if(!p.WaitForExit(1500)&&!p.HasExited)p.Kill();}catch{}finally{p.Dispose();}
    }
    public void Dispose(){timer.Dispose();lock(gate)Close();}
}
