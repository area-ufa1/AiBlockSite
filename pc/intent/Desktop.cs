using System;
using System.IO;
using System.Diagnostics;
using System.Linq;
using System.Runtime.InteropServices;
using System.Windows.Automation;
using System.Text.RegularExpressions;
using System.Collections.Generic;

static class ChannelUI {
    [DllImport("user32.dll")] internal static extern IntPtr GetForegroundWindow();
    [DllImport("user32.dll")] static extern uint GetWindowThreadProcessId(IntPtr hwnd,out int pid);
    static readonly string Telegram=Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData),"Telegram Desktop","Telegram.exe");
    internal static AutomationElement? Root() {
        var h=GetForegroundWindow();
        GetWindowThreadProcessId(h,out var pid);
        if(pid<=0)return null;
        using var p=Process.GetProcessById(pid);
        if(!p.ProcessName.Equals("Telegram",StringComparison.OrdinalIgnoreCase)||
            !Telegram.Equals(p.MainModule?.FileName,StringComparison.OrdinalIgnoreCase)) return null;
        return AutomationElement.FromHandle(h);
    }
    internal static AutomationElement? Child(AutomationElement? e,string name) {
        if(e==null)return null;
        var xs=e.FindAll(TreeScope.Children,new PropertyCondition(AutomationElement.ClassNameProperty,"class "+name));
        return xs.Count==1?xs[0]:null;
    }
    static AutomationElement? FindMain(AutomationElement root) {
        foreach(AutomationElement e in root.FindAll(TreeScope.Children,new PropertyCondition(AutomationElement.ClassNameProperty,"class Ui::RpWidget"))) {
            var holder=Child(e,"Ui::RpWidget");
            var main=Child(holder,"MainWidget");
            if(main!=null) return main;
        }
        return null;
    }
    static AutomationElement? Chat(AutomationElement root) => Child(FindMain(root),"HistoryView::ChatWidget");
    static AutomationElement? Action(AutomationElement? chat)=>Child(Child(chat,"HistoryView::BottomControls"),"HistoryView::ChannelBarButton");
    internal static bool Permit(string action,bool broadcastOnlyAction,bool history) {
        if(!history)return false;
        return action.Trim().ToLowerInvariant() switch {
            "join channel" or "подписаться" or "подписаться на канал"=>true,
            "mute" or "unmute" or "вкл. звук" or "выкл. звук" or "включить звук" or "выключить звук" => broadcastOnlyAction,
            _=>false
        };
    }
    internal static string[] ReadIfConfirmed(string action,bool proof,bool valid,Func<string[]> read)
        =>Permit(action,proof,valid)?read():[];
    // A mute action is also used in special chats. Require a second broadcast-only control.
    static bool Gift(AutomationElement chat) {
        var bottom=Action(chat);
        if(bottom==null)return false;
        foreach(AutomationElement b in bottom.FindAll(TreeScope.Children,new PropertyCondition(AutomationElement.ClassNameProperty,"class Ui::IconButton")))
            if(!b.Current.IsOffscreen && b.Current.Name.Trim().ToLowerInvariant() is "send a gift" or "отправить подарок" or "подарить подарок" or "direct messages" or "личные сообщения")
                return true;
        return false;
    }
    internal sealed record Frame(AutomationElement Chat, AutomationElement List, System.Windows.Rect Area,string[] Lines);
    static bool Visible(AutomationElement x)=>!x.Current.IsOffscreen && !x.Current.BoundingRectangle.IsEmpty;
    static (AutomationElement chat,AutomationElement list,string action,bool proof)? Identify() {
        var root=Root();if(root==null)return null;
        var chat=Chat(root);
        var b=Action(chat);
        if(chat==null||b==null||!Visible(b)||!Visible(chat))return null;
        var action=b.Current.Name;
        bool proof=!Permit(action,false,true)&&Gift(chat);
        if(!Permit(action,proof,true))return null;
        var list=Child(Child(chat,"Ui::ElasticScroll"),"HistoryView::ListWidget");
        if(list==null||!Visible(list))return null;
        return (chat,list,action,proof);
    }
    static bool Same(AutomationElement a,AutomationElement b)=>Automation.Compare(a,b);
    internal static bool Current(Frame frame) {
        var now=Identify();
        return now!=null&&Same(now.Value.chat,frame.Chat)&&Same(now.Value.list,frame.List);
    }
    internal static string ReadRow(string type,string cls,Func<bool> fresh,Func<string> read)
        =>type=="ControlType.ListItem" && cls=="" && fresh()?read():"";
    internal static Frame? Capture() {
        var gate=Identify();
        if(gate==null)return null;
        var (chat,list,action,proof)=gate.Value;
        var area=chat.Current.BoundingRectangle;
        var clip=System.Windows.Rect.Intersect(area,list.Current.BoundingRectangle);
        if(clip.IsEmpty || area.Width<120||area.Height<100)return null;
        var frame=new Frame(chat,list,area,[]);
        var lines=ReadIfConfirmed(action,proof,Current(frame),()=>{
            var result=new List<string>();
            // Never look at Dialogs::Widget, top-level window names, arbitrary descendants or edit controls.
            var rows=list.FindAll(TreeScope.Children,new PropertyCondition(AutomationElement.IsOffscreenProperty,false));
            for(int i=rows.Count-1;i>=0&&result.Count<8&&i>=rows.Count-60;i--){
                var row=rows[i];
                var pos=row.Current.BoundingRectangle;
                if(pos.IsEmpty || !clip.IntersectsWith(pos) || !Visible(row))continue;
                var text=ReadRow(row.Current.ControlType.ProgrammaticName,row.Current.ClassName,
                    ()=>Current(frame) && Same(TreeWalker.RawViewWalker.GetParent(row),list),()=>row.Current.Name.Trim());
                if(text.Length>0)result.Add(text[..Math.Min(text.Length,1400)]);
            }
            return result.ToArray();
        });
        return lines.Length>0 && Current(frame)?frame with { Lines=lines }:null;
    }
    internal static void Inspect(AutomationElement root) {
        var gate=Identify();
        Console.WriteLine("confirmed="+(gate!=null));
        if(gate!=null){
            var x=Capture();
            Console.WriteLine("visible channel items="+(x?.Lines.Length??0));
            Console.WriteLine("channel list rows="+gate.Value.list.FindAll(TreeScope.Children,Condition.TrueCondition).Count);
        }
    }
}
