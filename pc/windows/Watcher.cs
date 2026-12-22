using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.Linq;

sealed class Watcher : IDisposable {
    static readonly int Session=Process.GetCurrentProcess().SessionId;
    readonly Dictionary<int,Player> players=new Dictionary<int,Player>();
    readonly Dictionary<int,long> retry=new Dictionary<int,long>();
    public string Check(Action<string> warn) {
        var found=new HashSet<int>();
        string status="Ожидание Player";
        string error=null;
        foreach(var p in Process.GetProcessesByName("RobloxPlayerBeta")) {
            int pid=p.Id;
            bool adopted=false;
            try {
                if(p.SessionId!=Session) continue;
                found.Add(pid);
                long next;
                if(retry.TryGetValue(pid,out next) && Player.Clock.ElapsedMilliseconds<next) {
                    error="Нет привязки Player"; continue;
                }
                Player active;
                if(players.TryGetValue(pid,out active) && !active.Alive) Drop(pid);
                if(!players.TryGetValue(pid,out active)) {
                    players[pid]=active=new Player(p);
                    adopted=true;
                }
                switch(active.Enforce(()=>Native.Load(Native.FileName))) {
                    case "denied": warn("Игра вне списка. Закрываю Player."); status="Закрываю Player"; break;
                    case "unknown": warn("Игра не определена за 5 секунд. Закрываю Player."); status="Закрываю Player"; break;
                    case "closing": case "closed": status="Закрываю Player"; break;
                    case "menu": status="Меню Player доступно"; break;
                    case "allowed": status="Игра разрешена"; break;
                    case "format": error="Формат журнала изменился"; break;
                    default: status="Проверяю вход"; break;
                }
                retry.Remove(pid);
            } catch(Exception) {
                Drop(pid); retry[pid]=Player.Clock.ElapsedMilliseconds+3000;
                error="Нет привязки Player";
            } finally { if(!adopted) p.Dispose(); }
        }
        foreach(int id in players.Keys.Where(k=>!found.Contains(k)).ToArray()) Drop(id);
        foreach(int id in retry.Keys.Where(k=>!found.Contains(k)).ToArray()) retry.Remove(id);
        return error??status;
    }
    void Drop(int id) {
        Player player;
        if(players.TryGetValue(id,out player)) { player.Dispose(); players.Remove(id); }
    }
    public void Dispose() { foreach(var player in players.Values) player.Dispose(); }
}
