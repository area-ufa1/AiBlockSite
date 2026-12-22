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
    internal static void Inspect(AutomationElement root) {
        var chat=Chat(root);var b=Action(chat);
        Console.WriteLine($"chat={chat!=null} action={b!=null} next={Child(chat,"HistoryView::PullToNextChannel::HintOverlay")!=null}");
        if(b!=null && !b.Current.IsOffscreen) {
            string name=b.Current.Name;
            Console.WriteLine("action="+(Regex.IsMatch(name,@"^[\p{L} ]{1,48}$")?name:"unrecognized"));
        }
    }
}
