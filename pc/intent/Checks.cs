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
        Console.WriteLine("PASS "+count);
    }
}
