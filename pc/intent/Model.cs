using System;
using System.IO;
using System.Linq;
using System.Collections.Generic;
using System.Text.RegularExpressions;
using Microsoft.ML.OnnxRuntime;
using Microsoft.ML.OnnxRuntime.Tensors;

// Same cased WordPiece vocabulary, 64-token cap and label set as the Android scorer.
sealed class Model : IDisposable {
    static string Asset(string name)=>Path.Combine(AppContext.BaseDirectory,"rubert",name);
    readonly Dictionary<string,long> ids=new(120000,StringComparer.Ordinal);
    readonly HashSet<int> positive=File.ReadLines(Asset("positive.txt")).Select(int.Parse).ToHashSet();
    readonly SessionOptions options=new(){InterOpNumThreads=1,IntraOpNumThreads=1,
        ExecutionMode=ExecutionMode.ORT_SEQUENTIAL,EnableCpuMemArena=false};
    readonly InferenceSession session;
    internal Model() {
        long i=0;
        foreach(var word in File.ReadLines(Asset("vocab.txt"))) ids[word]=i++;
        if(ids["[UNK]"]!=1 || ids["[CLS]"]!=2 || ids["[SEP]"]!=3) throw new InvalidDataException();
        options.AddSessionConfigEntry("session.intra_op.allow_spinning","0");
        session=new InferenceSession(Asset("text.onnx"),options);
    }
    long[] Encode(string text) {
        var result=new long[64]; result[0]=2; int count=1;
        foreach(Match m in Regex.Matches(Regex.Replace(text,@"[\p{Cf}\x00\uFFFD]",""),@"[\p{L}\p{M}\p{N}]+|[^\s\p{Z}]")) {
            string w=m.Value; int before=count, start=0;
            while(start<w.Length && count<63) {
                int end=w.Length<=100?w.Length:0;
                long id=1;
                while(end>start && !ids.TryGetValue((start==0?"":"##")+w[start..end],out id)) end--;
                if(end<=start) { count=before; result[count++]=1; break; }
                result[count++]=id; start=end;
            }
            if(count==63) break;
        }
        result[count++]=3;
        return result[..count];
    }
    public double Score(string text) {
        var tokens=Encode(text);
        var input=new DenseTensor<long>(tokens,new int[]{1,tokens.Length});
        using var output=session.Run(new[]{NamedOnnxValue.CreateFromTensor("ids",input)});
        var scores=output.Single().AsTensor<float>().ToArray();
        if(scores.Length!=393) throw new InvalidDataException();
        double max=scores.Max(),sum=0,chosen=0;
        for(int i=0;i<scores.Length;i++){
            double v=Math.Exp(scores[i]-max); sum+=v;
            if(positive.Contains(i)) chosen+=v;
        }
        return chosen/sum;
    }
    public void Dispose(){session.Dispose();options.Dispose();}
}
