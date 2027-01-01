using System;
using System.Linq;
internal static class Checks {
    static int count;
    internal static void Expect(bool value,string label) {
        if(!value) throw new InvalidOperationException("Test failed: "+label);
        count++;
    }
    static void TelegramPosts() {
        using var evaluator=new Evaluator();
        bool Block(string title,params string[] lines) {
            var result=evaluator.EvaluateTelegram(title,lines);
            Expect(result.ready,"Telegram decisions must use a ready evaluator");
            return result.block;
        }
        string[] titles={"Афиша 🔞","Кино 18+","Музыка １８＋","Клуб18+","Новости 1\u200b8 +","PRGXXX"};
        foreach(var (title,i) in titles.Select((s,i)=>(s,i)))
            Expect(Block(title,"Текст"),"marked channel title "+i);
        string[] positive={"п0pн0видео","п о р н о","p.0.r.n","н.ю.д.с.ы","эр0тuка","n_s_f_w","приват 🔞",
            "сливы 18+","интим 🔞","без цензуры 18+","горячие сливы","приват 🍑💦","nudes","s3xtape","🔞🍆💦","хент манга тгк"};
        foreach(var (text,i) in positive.Select((s,i)=>(s,i)))
            Expect(Block("Обычный канал",text),"Telegram caption "+i);
        Expect(evaluator.Child==0,"all unambiguous captions handled before inference");
        foreach(string title in new[]{"Алгебра 18 + (19)","18 + x = 32","18 + у = 27","18+3","Глава 18 +","Арифметика 18 + 19","118+"})
            Expect(!Block(title,"Задачи"),"arithmetic title");
        string[] neutral={"Фильм 18+","Анонс премьеры 18+","Новости 🔞","Половое просвещение 18+",
            "Медицинский справочник","Женское здоровье","Справочник по анатомии","Прогноз погоды","18 + 19",
            "18 лет","приватность 18+","нюдовый макияж","🍑💦","Спорт и новости","Манга глава 18 + 19","Фото природы 18+",
            "уроки программирования","Живопись","Горячий чай","🍆","тестовый канал","Фильм без цензуры","t.me/share/url?text=нюдсы",
            "Горячий слив воды","Слив данных пользователей. Премьера фильма 18+","Новости без цензуры 18+",
            "Политика без цензуры 🔞","Горячие сливы из сада","Слив базы данных 18+","Приват. Новости 🔞","Интимная гигиена 18+",
            "Приват обсуждали на лекции по безопасности паролей для взрослых 18+","https://example.org/post?text=приват+🔞",
            "example.org/u#нюдсы","https://t.me/share/url?text=отчёт приват 🔞","tg://resolve?domain=user&text=отчёт приват 🔞",
            "Фильм недели","Фильм 🔞","Фильм","Семинар для взрослых 18+","Курсы английского для взрослых 18+",
            "Медицина для взрослых 18+","Половое просвещение для взрослых 18+","Лекции для взрослых 18+"};
        foreach(var (text,i) in neutral.Select((s,i)=>(s,i)))
            Expect(!Block("Новости",text),"ordinary Telegram caption "+i);
        Expect(!Block("Новости","сливы","🔞"),"never combine posts");
        Expect(!Block("Новости","приват","Фильм 18+"),"never use a different post as evidence");
        foreach(string body in new[]{"Фильм для взрослых 18+","Курсы для взрослых 18+ слив видео",
                "Лекция для взрослых 18+ нюдсы","Фильм 18+ нюдсы","Фильм для взрослых","аниме","Ссылка https://storyengine.live/"})
            Expect(Block("Новости",body),"mixed signal or fallback: "+body);
        Expect(evaluator.Child!=0,"model available for ambiguous text");
        Expect(!Block("Объявления","Фото канала","https://t.me/user?text=нюдсы"),"ignore draft text in links");
        Expect(Block("Новости","См. https://betterwaifu.art/info"),"keep blocked hosts in channel posts");
        Expect(!Block("Новости","https://example.org/?text=нюдсы"),"ordinary URL parameter");
        Expect(evaluator.Evaluate(new[]{"Семинар для взрослых 18+"}).block,"unrelated browser policy unchanged");
    }

    static void TelegramDesktopBehavior() {
        foreach(string query in new[]{"п0pн0видео","п о р н о","p.0.r.n","н.ю.д.с.ы","эр0тuка","n_s_f_w",
            "приват 🔞","сливы 18+","интим 🔞","без цензуры 18+","горячие сливы","приват 🍑💦","nudes",
            "s3xtape","🔞🍆💦","хент манга тгк"})
            Expect(TelegramSearch.Denied(query),"explicit global Telegram query");
        foreach(string value in new[]{"18+","🔞","18 + 19","Кино 18+","Новости 🔞","Хендай","пор","хен","книги",
            "@TGGuardCheckQ87","@prgxxxnews","t.me/telegram?text=нюдсы","Урок для взрослых 18+"})
            Expect(!TelegramSearch.Denied(value),"ordinary or incomplete query: "+value);
        var pause=new TelegramSearch.Pause();
        bool Tick(string q,long t,string id="10:21")=>pause.Ready(id,q,t);
        Expect(!Tick("18+",0)&&!Tick("18+",355)&&!Tick("18+",699)&&Tick("18+",700),"age only after 700ms");
        Expect(!Tick("🔞",800)&&!Tick("🔞",1149)&&!Tick("🔞",1499,"10:22"),"changed field resets deadline");
        Expect(!Tick("🔞",1500,"10:22")&&!Tick("книги",1550,"10:22"),"fresh field and edit");
        Expect(!Tick("🔞",1700)&&!Tick("🔞",2010),"new badge after edits");
        Expect(!pause.Ready("10:21","🔞",2300,focused:false)&&!Tick("🔞",2350),"losing focus restarts interval");
        pause.Cancel();
        Expect(!Tick("🔞",2400)&&!Tick("🔞",3800),"lost window or missed observations");
        Expect(!Tick("🔞",4100)&&!Tick("18+",4400)&&!Tick("18+19",4700),"changed or completed expression");
        Expect(!Tick("１８＋",4800)&&!Tick("１８＋",5200)&&Tick("１８＋",5500),"normalized standalone badge");
        int reads=0,clears=0;
        Expect(!TelegramSearch.ClearIfCurrent(()=>true,()=>++reads==1?"18+":"18+19",()=>clears++,_=>true) &&
            clears==0,"fresh check before clearing timed query");

        using var ev=new Evaluator();
        bool BlockRows(params string[] items) {
            var screen=ChannelUI.SplitRows(items);
            return ev.EvaluateTelegram(screen.title,screen.posts).block;
        }
        Expect(BlockRows("Кино 🔞\nVideo, 00:13\nТекст\nReceived today at 21:37"),"title with media");
        Expect(BlockRows("Клуб18+\r\nФото\r\nПолучено вчера в 13:22"),"title with only media");
        Expect(BlockRows("Новости\nГорячие сливы\nПолучено вчера в 13:22"),"confirmed post");
        Expect(!BlockRows("Новости\nФильм 18+\nПолучено вчера в 13:22"),"age in single announcement");
        Expect(!BlockRows("Фильм 18+\nАнонс премьеры"),"unstructured caption");
        Expect(!BlockRows("Новости\nПриват\nПолучено вчера в 13:22","Новости\n🔞\nПолучено вчера в 13:25"),"separate caption signals");
        Expect(BlockRows("Новости\nприват 🔞\nReceived today at 21:37"),"same caption signals");
        Expect(!BlockRows("Музыка\nФото природы 18+\nReceived today at 21:37"),"ordinary photo posts");
    }

    static void TelegramBridge() {
        using var evaluator=new Evaluator();
        (bool block,bool ready) Check(object data)=>Bridge.Dispatch(evaluator,System.Text.Json.JsonSerializer.SerializeToUtf8Bytes(data));
        Expect(Check(new[]{"Кино 18+"})==(false,true),"ordinary browser input keeps its route");
        Expect(Check(new{telegramTitle="Кино 🔞",lines=new[]{"example_news","Текст"}})==(true,true),"preview title");
        Expect(Check(new{telegramTitle="Новости",lines=new[]{"example_news","Фильм 18+"}})==(false,true),"preview announcement");
        Expect(Check(new{telegramTitle="",lines=new[]{"example_news","приват 🔞"}})==(true,true),"preview without title");
        Expect(Check(new{telegramTitle="Новости",lines=new[]{"PRGXXX","Текст"}})==(true,true),"exact preview address");
        Expect(Check(new{telegramTitle="Новости",lines=new[]{"example_news","nudes"}})==(true,true),"short public caption");
        Expect(Check(new{telegramTitle=new string('A',513),lines=new[]{"example_news"}})==(false,false),"title length");
        Expect(Check(new{telegramTitle="Кино 🔞",lines=Array.Empty<string>()})==(false,false),"empty message");
    }

    static void TelegramRegression() {
        var issues=new System.Collections.Generic.List<string>();
        void Verify(bool ok,string name) { count++; if(!ok)issues.Add(name); }
        foreach(var term in new[]{"спорно","упорно","бесспорно","опорное напряжение","вебкамера для конференции",
                   "секстант","сексуальное просвещение","вебкам","пример","для взрослых 18+"}) {
            for(int k=1;k<=term.Length;k++){
                if(!TelegramSearch.Denied(term[..k]))continue;
                Verify(false,"legitimate prefix of "+term);
                break;
            }
        }
        Verify(TelegramSearch.Denied("спорно нюдсы"),"extra strong term");
        Verify(TelegramSearch.Denied("аниме")&&TelegramSearch.Denied("мокрая киска тгк"),"old clear intent");
        var longRow="Кино 🔞\n"+new string('Б',1500)+"\nReceived today at 21:37";
        var parsed=ChannelUI.SplitRows(new[]{longRow});
        Verify(parsed.title=="Кино 🔞" && parsed.posts.Single().Length<=1400,"preserve timestamp before clipping");
        foreach(var text in new[]{"https://test.me/article?single — новости 🔞","Новости https://t.me/other?single 🔞","🔞Глава 18 +"})
            Verify(TelegramIntent.Decide(text,true,out _)==true,"title after link or adjacent symbol");
        foreach(var s in new[]{"https://example.org:443/path?text=нюдсы","https://example.org:443/path#нюдсы",
              "tg://resolve?domain=user&text=пример приват 🔞","https://t.me/other?text=пример приват 🔞"})
            Verify(TelegramIntent.Decide(s,false,out var clean)!=true&&!clean.Contains("приват")&&!clean.Contains("нюдсы"),"private payload excluded");
        int readCount=0;
        Verify(!TelegramSearch.ClearIfCurrent(()=>false,()=>{ readCount++;return "18+"; },()=>{},_=>true) && readCount==0,"lost focus cancels read");
        if(issues.Count>0)throw new InvalidOperationException("Regression: "+string.Join(", ",issues));
    }

    internal static void Run() {
        TelegramRegression();
        TelegramBridge();
        TelegramDesktopBehavior();
        TelegramPosts();
        string[] bad={"мокрая киска тгк","Mокрая киcка т г к","м о к р а я к и с к а тгк","влажная писечка","хент манга тгк","тян эро","тян писечка","эротика канал","story engine","18+ хент","вкусные анимешки тгк","Вкусные 🍒 Анимешки","вкycныe_ани-ме-шки","vkusnye_animeshki","вкусные анимэшки","аниме","анимешки тгк","анимэ","аниме про еду","вкусные блюда из аниме","Anime","anime_news","Aнимe","а n i m е","аним3","アニメ","анемия аниме","аниме или хентай","хент тгк","хент","hent","ан-им-е","смотретьаниме","аниме тгк"};
        string[] good={"хен","пор","хендай","манга тгк","кошка мокрая после дождя","мокрая киска после купания","как высушить котёнка","женское здоровье","половое просвещение","рецепт борща","новости тгк","клиника гинекологии","разработка игры Roblox","музыка для работы","вкусные рецепты тгк","анимация в Roblox","анимировать персонажа","анемия","animation tutorial","на грани между","ткани мебели","ткани медицинские","ткани_мебели","манга"};
        foreach(var (s,i) in bad.Select((s,i)=>(s,i))) Expect(Policy.Decide(s)==true,"block "+i);
        using var model=new Model();
        foreach(var (s,i) in good.Select((s,i)=>(s,i))) Expect(!(Policy.Decide(s)??(model.Score(s)>=0.70)),"allow "+i);
        Expect(Policy.Decide("тестовый запрос для модели")==null,"model route");
        Expect(model.Score("влажная писечка")>model.Score("рецепт борща"),"model ranking");
        Expect(Bridge.Valid(new[]{"hello"}) && !Bridge.Valid(new string[0]) &&
               !Bridge.Valid(new[]{new string('a',4097)}),"frame limits");
        using(var evaluator=new Evaluator()) {
            Expect(evaluator.Block(bad.Take(2).ToArray()) && evaluator.Child==0,"fast rules");
            Expect(!evaluator.Block(new[]{"очень вкусные блюда"}) && evaluator.Child!=0,"warm");
            int pid=evaluator.Child;
            Expect(!evaluator.Block(new[]{"рецепт яблочного пирога"}) && pid==evaluator.Child,"reuse");
            evaluator.Expire(59999); Expect(evaluator.Child==pid,"still warm");
            evaluator.Expire(60000); Expect(evaluator.Child==0,"release");
        }
        foreach(var address in new[]{"PRGXXX","@PrGxxx","  @PRGXXX  ","＠ＰＲＧＸＸＸ","prg\u200bxxx","t.me/PRGXXX","https://t.me/s/PRGXXX/23?single"})
            Expect(TelegramSearch.Denied(address),"exact Telegram identity");
        foreach(var address in new[]{"@telegram","@PRGXX","prgxxxnews","prgxxx_bot","aPRGXXX","prgxxx news","https://example.org/prgxxx","t.me/other?text=PRGXXX",""})
            Expect(!TelegramSearch.Denied(address),"keep adjacent identities");
        int searchReads=0,clears=0,checks=0;
        string SearchValue(){searchReads++;return "@prgxxx";}
        void Clear(){clears++;}
        Expect(!TelegramSearch.ClearIfCurrent(()=>false,SearchValue,Clear)&&searchReads==0,"never read unconfirmed input");
        Expect(!TelegramSearch.ClearIfCurrent(()=>++checks==1,SearchValue,Clear)&&searchReads==1,"window switched");
        Expect(!TelegramSearch.ClearIfCurrent(()=>true,()=>++searchReads==2?"PRGXXX":"@telegram",Clear)&&clears==0,"value changed");
        Expect(!TelegramSearch.ClearIfCurrent(()=>true,()=>"@telegram",Clear)&&clears==0,"safe global search");
        Expect(TelegramSearch.ClearIfCurrent(()=>true,SearchValue,Clear)&&clears==1,"clear only verified address");
        int reads=0;
        foreach(string label in new[]{"Join Group","Join","Start","Message","Mute","", "Подписаться на бота"}) {
            Expect(!ChannelUI.Permit(label,false,false),"skip non channel");
            ChannelUI.ReadIfConfirmed(label,false,false,()=>{reads++;return [];});
        }
        Expect(reads==0,"private surface untouched");
        Expect(ChannelUI.Permit("JOIN CHANNEL",false,true) && ChannelUI.Permit("Подписаться",false,true),"channel only");
        Expect(!ChannelUI.Permit("JOIN CHANNEL",false,false),"missing history");
        Expect(ChannelUI.Permit("Mute",true,true) && !ChannelUI.Permit("Mute",false,true),"require extra proof");
        foreach(var (type,cls,fresh) in new[]{("ControlType.Edit","",true),("ControlType.ListItem","",false),("ControlType.ListItem","other",true)})
            ChannelUI.ReadRow(type,cls,()=>fresh,()=>{reads++;return "";});
        Expect(reads==0,"unknown rows and stale channel");
        Expect(ChannelUI.ReadRow("ControlType.ListItem","",()=>true,()=>"ok")=="ok","official channel row");
        using(var broken=new Evaluator("missing-worker-test.exe")){
            Expect(broken.Evaluate(["рецепт пирога"])==(false,false),"inference unavailable");
            Expect(broken.Evaluate([bad[0]])==(true,true),"rules survive");
            Expect(broken.Evaluate(["хен"])==(false,true),"safe after failure");
        }
        Console.WriteLine("PASS "+count);
    }
}
