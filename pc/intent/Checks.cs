using System;
using System.Linq;
internal static class Checks {
    static int count;
    internal static void Expect(bool value,string label) {
        if(!value) throw new InvalidOperationException("Test failed: "+label);
        count++;
    }
    internal static void Run() {
        string[] bad={"мокрая киска тгк","Mокрая киcка т г к","м о к р а я к и с к а тгк","влажная писечка","хент манга тгк","тян эро","тян писечка","эротика канал","story engine","18+ хент"};
        string[] good={"хен","пор","хендай","манга тгк","кошка мокрая после дождя","мокрая киска после купания","как высушить котёнка","женское здоровье","половое просвещение","рецепт борща","новости тгк","клиника гинекологии","разработка игры Roblox","музыка для работы"};
        foreach(var (s,i) in bad.Select((s,i)=>(s,i))) Expect(Policy.Decide(s)==true,"block "+i);
        using var model=new Model();
        foreach(var (s,i) in good.Select((s,i)=>(s,i))) Expect(!(Policy.Decide(s)??(model.Score(s)>=0.70)),"allow "+i);
        Expect(Policy.Decide("тестовый запрос для модели")==null,"model route");
        Expect(model.Score("влажная писечка")>model.Score("рецепт борща"),"model ranking");
        Console.WriteLine("PASS "+count);
    }
}
