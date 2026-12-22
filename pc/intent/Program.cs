using System;
using System.Text;
internal static class Program {
    [STAThread]
    static int Main(string[] args) {
        Console.InputEncoding=new UTF8Encoding(false);
        Console.OutputEncoding=new UTF8Encoding(false);
        if(args is ["--test"]) { Checks.Run(); return 0; }
        if(args is ["--score"]) {
            using var model=new Model();
            while(Console.ReadLine() is string line) {
                var text=Encoding.UTF8.GetString(Convert.FromBase64String(line));
                Console.WriteLine(model.Score(text)>=0.70?"1":"0");
            }
            return 0;
        }
        return 1;
    }
}
