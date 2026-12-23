using System;
using System.Linq;
internal static class Checks {
    static int count;
    internal static void Expect(bool value,string label) {
        if(!value) throw new InvalidOperationException("Test failed: "+label);
        count++;
    }
    internal static void Run() {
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
