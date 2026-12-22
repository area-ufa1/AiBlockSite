using System;
using System.Diagnostics;
using System.IO;
using System.Linq;
using System.Text;
using System.Text.RegularExpressions;

sealed class Player : IDisposable {
    static readonly string Base=Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),"Roblox");
    static readonly int Session=Process.GetCurrentProcess().SessionId;
    static readonly Regex Name=new Regex(@"\A[0-9.]+_\d{8}T\d{6}Z_Player_[A-Fa-f0-9]+_last\.log\z");
    readonly Process proc;
    readonly DateTime born;
    readonly string path;
    public readonly JoinState State=new JoinState();
    public static readonly Stopwatch Clock=Stopwatch.StartNew();
    FileStream log;
    readonly StringBuilder partial=new StringBuilder();
    readonly byte[] bytes=new byte[32768];
    public int Id { get { return proc.Id; } }
    public bool Alive { get { return !proc.HasExited && proc.StartTime.ToUniversalTime()==born; } }
    public static bool ValidPath(string exe) {
        string root=Path.Combine(Base,"Versions")+@"\";
        return exe.StartsWith(root,StringComparison.OrdinalIgnoreCase)
            && Regex.IsMatch(exe.Substring(root.Length),@"\Aversion-[0-9a-f]+\\RobloxPlayerBeta\.exe\z",RegexOptions.IgnoreCase);
    }
    public Player(Process p) {
        proc=p;
        born=p.StartTime.ToUniversalTime();
        path=p.MainModule.FileName;
        if (!ValidPath(path) || p.SessionId!=Session) throw new InvalidOperationException("path");
        if (!Binding.Mine(p)) throw new InvalidOperationException("owner");
        if (!Binding.Signed(path)) throw new InvalidOperationException("signature");
        if (!Alive) throw new InvalidOperationException("ended");
    }
    void Bind() {
        foreach(var file in new DirectoryInfo(Path.Combine(Base,"logs")).GetFiles("*_Player_*_last.log")
                .Where(f=>Name.IsMatch(f.Name) && f.CreationTimeUtc>=born.AddSeconds(-1))) {
            var stream=file.Open(FileMode.Open,FileAccess.Read,FileShare.ReadWrite|FileShare.Delete);
            if (!Binding.Held(stream.SafeFileHandle,Id)) { stream.Dispose(); continue; }
            if (log!=null) { stream.Dispose(); throw new InvalidOperationException("ambiguous"); }
            log=stream;
        }
        if (log==null) throw new InvalidOperationException("unbound");
    }
    public void Read() {
        if(log==null) Bind();
        if(!Alive || !Binding.Held(log.SafeFileHandle,Id) || log.Length<log.Position)
            throw new InvalidOperationException("stale");
        int n;
        while((n=log.Read(bytes,0,bytes.Length))>0) {
            for(int i=0;i<n;i++) {
                if(bytes[i]==10) {
                    State.Feed(partial.ToString().TrimEnd('\r'),Clock.ElapsedMilliseconds);
                    partial.Clear();
                } else if (partial.Length<65536) partial.Append((char)bytes[i]);
            }
        }
    }
    int sent=-1;
    long sentAt;
    public string Enforce(Func<Settings> current) {
        Read();
        if (State.Invalid) return "format";
        if (!State.Block(current(),Clock.ElapsedMilliseconds)) { sent=-1; return State.Place==null?"menu":State.Universe==null?"pending":"allowed"; }
        int revision=State.Revision;
        bool force=revision==sent;
        if (force && Clock.ElapsedMilliseconds-sentAt<2000) return "closing";
        proc.Refresh();
        if (!Alive || proc.SessionId!=Session || proc.MainModule.FileName!=path || !Binding.Mine(proc))
            throw new InvalidOperationException("identity");
        var rules=current();
        Read();
        if (partial.Length>0 || State.Revision!=revision || !State.Block(rules,Clock.ElapsedMilliseconds) || !Alive)
            return "changed";
        if (force) { proc.Kill(); return "closed"; }
        proc.CloseMainWindow();
        sent=revision; sentAt=Clock.ElapsedMilliseconds;
        return State.Universe==null?"unknown":"denied";
    }
    public void Dispose() { if(log!=null) log.Dispose(); proc.Dispose(); }
}
