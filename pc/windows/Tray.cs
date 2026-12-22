using System;
using System.Drawing;
using System.Diagnostics;
using System.IO;
using System.Linq;
using System.Threading;
using System.Windows.Forms;

sealed class Tray : ApplicationContext {
    readonly Form window=new Form { Text="Страж вкладок · Roblox", ClientSize=new Size(510,408),
        FormBorderStyle=FormBorderStyle.FixedDialog,MaximizeBox=false,StartPosition=FormStartPosition.CenterScreen,
        Font=new Font("Segoe UI",10),AutoScaleMode=AutoScaleMode.Dpi };
    readonly NotifyIcon icon=new NotifyIcon { Icon=SystemIcons.Shield, Text="Страж Roblox" };
    readonly Label state=new Label(), delay=new Label(), fault=new Label();
    readonly ListBox list=new ListBox();
    readonly TextBox universe=new TextBox(), place=new TextBox();
    readonly Button toggle=new Button(), add=new Button(), request=new Button(), quit=new Button(), remove=new Button(), uninstall=new Button();
    readonly System.Windows.Forms.Timer tick=new System.Windows.Forms.Timer { Interval=500 };
    readonly Watcher watch=new Watcher();
    Settings c;
    bool closing;
    string lastError;
    void Put(Control item,int x,int y,int w,int h,string text) {
        item.SetBounds(x,y,w,h); item.Text=text; window.Controls.Add(item);
    }
    void Open() { window.Show(); window.WindowState=FormWindowState.Normal; window.Activate(); }
    void Notice(string msg) { icon.ShowBalloonTip(3500,"Страж Roblox",msg,ToolTipIcon.Info); }
    bool Yes(string q) { return MessageBox.Show(window,q,"Страж Roblox",MessageBoxButtons.YesNo)==DialogResult.Yes; }
    void Edit(Action edit,bool weak) {
        if(weak && !c.CanEdit(Settings.Now)) return;
        try {
            edit();
            if(weak) c.Requested=0;
            Native.Save(c,Native.FileName);
        } catch(Exception) {
            c=Native.Load(Native.FileName);
            MessageBox.Show(window,"Не удалось сохранить настройки.");
        }
        RefreshList(); Update();
    }
    void RefreshList() {
        list.Items.Clear();
        foreach(var entry in c.Places) list.Items.Add(entry.Value+"   /   "+entry.Key);
    }
    void Update() {
        long now=Settings.Now, elapsed=now-c.Requested;
        bool unlocked=c.CanEdit(now);
        bool pending=c.Requested>0 && elapsed<1500000;
        request.Text=pending?"Отменить запрос":"Запросить изменение";
        delay.Text=unlocked?"Подтвердите за "+TimeSpan.FromMilliseconds(1500000-elapsed).ToString(@"mm\:ss"):
            pending?"До изменений "+TimeSpan.FromMilliseconds(Math.Max(0,1200000-elapsed)).ToString(@"mm\:ss"):
            "Ожидание 20 мин · затем 5 мин на выбор";
        toggle.Text=c.Enabled?"Отключить режим":"Включить режим";
        toggle.Enabled=!c.Enabled || unlocked;
        quit.Enabled=uninstall.Enabled=!c.Enabled || unlocked;
        add.Enabled=unlocked;
        remove.Enabled=list.SelectedIndex>=0;
        string msg;
        try { msg=c.Enabled?watch.Check(Notice):"Выключено"; }
        catch(Exception) { msg="Ошибка проверки"; }
        if(msg.StartsWith("Нет") || msg.StartsWith("Ошибка") || msg.StartsWith("Формат")) {
            if(lastError!=msg) Notice(msg+". Защита Player не подтверждена.");
            lastError=msg; fault.Text="Последний сбой: "+msg+". Повторная проверка автоматическая.";
        }
        state.Text=(c.Enabled?"Включено   ·   ":"")+msg;
        icon.Text="Страж Roblox · "+msg;
    }
    void Stop(bool delete) {
        if(!Yes(delete?"Отключить режим, удалить компонент и вернуть файлы расширения?":"Отключить режим и выйти до нового запуска?")) return;
        if(c.Enabled) Edit(()=>c.Enabled=false,true);
        if(c.Enabled) return;
        if(delete) {
            var si=new ProcessStartInfo(Environment.SystemDirectory+@"\WindowsPowerShell\v1.0\powershell.exe",
                "-NoProfile -File \""+Path.Combine(Native.Folder,"remove.ps1")+"\" -TrayPid "+Process.GetCurrentProcess().Id);
            si.WindowStyle=ProcessWindowStyle.Hidden;
            Process.Start(si);
        }
        closing=true; ExitThread();
    }
    public Tray(EventWaitHandle show,bool open) {
        c=Native.Load(Native.FileName);
        window.FormClosing+=(s,e)=>{ if(!closing && e.CloseReason==CloseReason.UserClosing) { e.Cancel=true; window.Hide(); } };
        icon.DoubleClick+=(s,e)=>Open();
        var menu=new ContextMenuStrip();
        menu.Items.Add("Настройки Roblox",null,(s,e)=>Open());
        icon.ContextMenuStrip=menu; icon.Visible=true;
        Put(state,16,13,476,24,"");
        Put(fault,16,38,476,42,"Studio и меню Player доступны. Закрытие окна свернёт его в трей.");
        Put(new Label(),16,81,476,23,"Разрешённые игры   ·   universeId  /  placeId");
        Put(list,16,107,365,87,""); Put(remove,389,107,105,34,"Убрать");
        Put(new Label(),16,194,176,23,"Номер игры"); Put(new Label(),203,194,167,23,"Номер места");
        Put(universe,16,218,177,28,""); Put(place,203,218,178,28,""); Put(add,389,215,105,32,"Добавить");
        Put(delay,16,265,285,46,""); Put(request,306,263,188,36,"");
        Put(toggle,16,317,175,37,""); Put(quit,201,317,102,37,"Выйти"); Put(uninstall,313,317,181,37,"Удалить компонент");
        Put(new Label(),16,366,480,38,"Изменения действуют для Player и Chrome на этом компьютере.");
        request.Click+=(s,e)=>Edit(()=>c.Requested=c.Requested>0 && Settings.Now-c.Requested<1500000?0:Settings.Now,false);
        toggle.Click+=(s,e)=>{
            if(!c.Enabled && c.Places.Count==0 && !Yes("Список пуст. Закрывать Player при входе в любую игру?")) return;
            Edit(()=>{ c.Enabled=!c.Enabled; c.Requested=0; },c.Enabled);
        };
        add.Click+=(s,e)=>{
            string u=universe.Text.Trim(), p=place.Text.Trim();
            if(!Settings.Id(u)||!Settings.Id(p)||c.Places.ContainsKey(p)) {
                MessageBox.Show(window,"Нужны два положительных номера. Место должно быть новым."); return;
            }
            if(Yes("Подтверждаете, что это ваш проект в Creator Dashboard?")) Edit(()=>c.Add(u,p),true);
        };
        remove.Click+=(s,e)=>{
            if(list.SelectedIndex<0) return;
            string key=c.Places.Keys.ElementAt(list.SelectedIndex);
            if(Yes("Убрать место из списка? Если оно последнее в списке, Player будет закрываться при входе в любую игру."))
                Edit(()=>c.Places.Remove(key),false);
        };
        quit.Click+=(s,e)=>Stop(false); uninstall.Click+=(s,e)=>Stop(true);
        tick.Tick+=(s,e)=>{ if(show.WaitOne(0)) Open(); Update(); };
        RefreshList(); Update(); tick.Start();
        if(open) Open();
    }
    protected override void Dispose(bool disposing) {
        if(disposing) { tick.Dispose(); icon.Visible=false; icon.Dispose(); watch.Dispose(); window.Dispose(); }
        base.Dispose(disposing);
    }
}
