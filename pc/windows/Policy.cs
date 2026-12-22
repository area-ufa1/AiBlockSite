using System;
using System.Collections.Generic;
using System.Text.RegularExpressions;

sealed class Settings {
    public bool Enabled;
    public long Requested;
    public Dictionary<string,string> Places = new Dictionary<string,string>();
    public static long Now { get { return DateTime.UtcNow.Ticks / TimeSpan.TicksPerMillisecond; } }
    public static bool Id(string s) { return s != null && Regex.IsMatch(s, @"\A[1-9][0-9]{0,18}\z"); }
    public void Add(string universe,string place) {
        if (!Id(universe) || !Id(place)) throw new ArgumentException();
        Places.Add(place,universe);
    }
    public bool CanEdit(long now) {
        return Requested > 0 && now-Requested >= 1200000 && now-Requested < 1500000;
    }
}

sealed class JoinState {
    const string Header=@"\A\d{4}-\d\d-\d\dT\d\d:\d\d:\d\d\.\d+Z,[\d.]+,[\da-fA-F]+,\d+ \[FLog::";
    static readonly Regex Join=new Regex(Header+@"Output\] ! Joining game '([0-9a-fA-F-]{36})' place ([1-9]\d{0,18}) at ");
    static readonly Regex Report=new Regex(Header+@"GameJoinLoadTime\] Report game_join_loadtime: placeid:([1-9]\d{0,18}), join_time:[\d.]+, universeid:([1-9]\d{0,18})(?:,|$)");
    static readonly Regex Exit=new Regex(Header+@"SingleSurfaceApp\] leaveUGCGameInternal\b");
    string job;
    long since;
    public int Revision;
    public string Universe, Place;
    public bool Invalid;
    public void Feed(string line,long now) {
        if (line.IndexOf("[FLog::",StringComparison.Ordinal)<0) return;
        if (Exit.IsMatch(line)) {
            job=Place=Universe=null; Invalid=false; Revision++; return;
        }
        var m=Join.Match(line);
        if (m.Success) {
            if (job==m.Groups[1].Value && Place==m.Groups[2].Value) return;
            job=m.Groups[1].Value; Place=m.Groups[2].Value; Universe=null;
            since=now; Invalid=false; Revision++; return;
        }
        m=Report.Match(line);
        if (m.Success) {
            if (Universe==null && Place!=null && Place!=m.Groups[1].Value) return;
            if (Place==m.Groups[1].Value && Universe==m.Groups[2].Value) return;
            if (Universe!=null) job=null;
            Place=m.Groups[1].Value; Universe=m.Groups[2].Value; Invalid=false; Revision++;
        } else if (Regex.IsMatch(line,Header+@"(?:GameJoinLoadTime\] Report game_join_loadtime:|Output\] ! Joining game |SingleSurfaceApp\] leaveUGCGameInternal)")) {
            Invalid=true; Revision++;
        }
    }
    public bool Block(Settings c,long now) {
        return c.Enabled && !Invalid && Place!=null &&
            (Universe!=null ? !c.Places.ContainsValue(Universe) : now-since>=5000);
    }
}
