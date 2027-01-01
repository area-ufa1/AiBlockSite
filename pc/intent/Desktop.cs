using System;
using System.IO;
using System.Diagnostics;
using System.Linq;
using System.Runtime.InteropServices;
using System.Windows.Automation;
using System.Text.RegularExpressions;
using System.Collections.Generic;

// Separate from the post classifier. No query goes to a worker, a log, or the clipboard.
static class TelegramSearch {
    static readonly Regex Address = new(@"\A(?:@?prgxxx|(?:https?://)?(?:www\.)?t\.me/(?:s/)?prgxxx(?:/[0-9]+)?/?(?:[?#]\S*)?)\z",
        RegexOptions.CultureInvariant|RegexOptions.IgnoreCase);
    internal static bool Denied(string value) => value.Length<=512 && !string.IsNullOrWhiteSpace(value) &&
        (Known(value) || TelegramIntent.Query(value));

    // Only keep a standalone badge during continuous observations of this exact field.
    internal sealed class Pause {
        string? field,badge;
        long began,last;
        internal void Cancel() { field=null;badge=null; }
        internal bool Ready(string source,string query,long now,bool focused=true) {
            if(!focused || query.Length>512 || !TelegramIntent.OnlyAge(query)) { Cancel();return false; }
            if(source!=field || query!=badge || now-last>500 || now<last) {
                field=source; badge=query; began=now;
            }
            last=now;
            return now-began>=700;
        }
    }
    static readonly Pause pause=new();
    internal static bool Known(string value) =>
        value.Length<=512 && Address.IsMatch(Regex.Replace(value.Normalize(System.Text.NormalizationForm.FormKC),@"\p{Cf}","").Trim());

    internal static bool ClearIfCurrent(Func<bool> valid,Func<string> read,Action clear,Func<string,bool>? matches=null) {
        if(!valid())return false;
        var value=read();
        if(!(matches??Denied)(value)||!valid()||read()!=value)return false;
        clear();
        return true;
    }

    static AutomationElement? SearchField(AutomationElement root) {
        var dialogs=ChannelUI.Child(ChannelUI.FindMain(root),"Dialogs::Widget");
        // Telegram Desktop global search has its own suggestions strip and close button.
        // Do not descend into the scroll pane, message history, or any other edit control.
        var strip=ChannelUI.Child(dialogs,"Dialogs::Suggestions");
        if(strip==null||strip.Current.IsOffscreen||strip.Current.BoundingRectangle.IsEmpty)return null;
        var header=ChannelUI.Child(dialogs,"Ui::RpWidget");
        var cross=ChannelUI.Child(header,"Ui::CrossButton");
        if(cross==null||cross.Current.IsOffscreen||cross.Current.ControlType!=ControlType.Button)return null;
        var field=ChannelUI.Child(ChannelUI.Child(header,"Ui::InputField"),"Ui::InputField::Inner");
        if(field==null||field.Current.IsOffscreen||field.Current.IsPassword||!field.Current.IsEnabled||
           !field.Current.HasKeyboardFocus||field.Current.ControlType!=ControlType.Edit||field.Current.BoundingRectangle.IsEmpty)return null;
        return field;
    }

    internal static bool Check() {
        var handle=ChannelUI.GetForegroundWindow();
        AutomationElement? original=null;
        ValuePattern? input=null;
        bool Fresh() {
            if(handle!=ChannelUI.GetForegroundWindow() || ChannelUI.Root() is not { } root ||
               SearchField(root) is not { } field || (original!=null && !Automation.Compare(original,field)) ||
               !field.TryGetCurrentPattern(ValuePattern.Pattern,out var pattern))return false;
            original=field;
            input=(ValuePattern)pattern;
            return !input.Current.IsReadOnly && field.Current.HasKeyboardFocus && handle==ChannelUI.GetForegroundWindow();
        }
        bool observe=false;
        bool Match(string value) {
            if(value.Length>512 || !TelegramIntent.OnlyAge(value))return Denied(value);
            var id=original!.GetRuntimeId();
            if(id==null||id.Length==0)return false;
            bool ready=pause.Ready(handle+":"+string.Join(".",id),value,Environment.TickCount64,original.Current.HasKeyboardFocus);
            observe=!ready;
            return ready;
        }
        try { return ClearIfCurrent(Fresh,()=>input!.Current.Value,()=>input!.SetValue(""),Match); }
        finally { if(!observe)pause.Cancel(); }
    }
}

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
    internal static AutomationElement? FindMain(AutomationElement root) {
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
    internal sealed record Frame(AutomationElement Chat, AutomationElement List, System.Windows.Rect Area,string[] Lines,string Title="");

    // The official client prefixes an accessible channel row with the author and ends
    // it with a timestamp. A free-form multiline caption alone is never a title.
    static readonly Regex Timestamp=new(@"^(?:Received|Sent|Published|Получено|Отправлено|Опубликовано)\b[^\n]{0,80}\d{1,2}:\d{2}[^\n]{0,16}$",
        RegexOptions.IgnoreCase|RegexOptions.CultureInvariant);

    internal static (string title,string[] posts) SplitRows(string[] lines) {
        string title="";
        var posts=new List<string>();
        foreach(string row in lines) {
            // Parse the final metadata before limiting text, even when captions are long.
            string body=row.Trim();
            int first=body.IndexOf('\n'), last=body.LastIndexOf('\n');
            if(first is >0 and <=257 && last>first && body.Length-last<=120 &&
               Timestamp.IsMatch(body[(last+1)..].Trim())) {
                var author=body[..first].Trim();
                if(title.Length==0)title=author;
                if(title==author)body=body[(first+1)..last].TrimEnd('\r');
            }
            int n=Math.Min(body.Length,1400);
            if(n>0 && char.IsHighSurrogate(body[n-1]))n--;
            posts.Add(body[..n]);
        }
        return (title,posts.ToArray());
    }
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
            // The post classifier never reads the sidebar, window title, arbitrary descendants or edits.
            var rows=list.FindAll(TreeScope.Children,new PropertyCondition(AutomationElement.IsOffscreenProperty,false));
            for(int i=rows.Count-1;i>=0&&result.Count<8&&i>=rows.Count-60;i--){
                var row=rows[i];
                var pos=row.Current.BoundingRectangle;
                if(pos.IsEmpty || !clip.IntersectsWith(pos) || !Visible(row))continue;
                var text=ReadRow(row.Current.ControlType.ProgrammaticName,row.Current.ClassName,
                    ()=>Current(frame) && Same(TreeWalker.RawViewWalker.GetParent(row),list),()=>row.Current.Name.Trim());
                if(text.Length>0)result.Add(text);
            }
            return result.ToArray();
        });
        if(lines.Length==0 || !Current(frame))return null;
        var (title,posts)=SplitRows(lines);
        return frame with { Title=title,Lines=posts };
    }
    internal static void Inspect(AutomationElement root) {
        var gate=Identify();
        Console.WriteLine("confirmed="+(gate!=null));
        if(gate!=null){
            var x=Capture();
            Console.WriteLine("visible channel items="+(x?.Lines.Length??0));
            Console.WriteLine("channel header available="+!string.IsNullOrWhiteSpace(x?.Title));
            Console.WriteLine("channel list rows="+gate.Value.list.FindAll(TreeScope.Children,Condition.TrueCondition).Count);
        }
    }
}
