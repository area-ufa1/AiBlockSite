using System;
using System.Collections.Generic;
using System.Linq;
using System.Text;
using System.Text.RegularExpressions;

// Only for a verified Telegram surface. Never combine different posts into one text.
internal static class TelegramIntent {
    static readonly Regex Invisible=new(@"[\p{Cf}\p{Mn}]");
    static readonly Regex Chapter=new(@"\b(глава|главы|том|chapter|volume)\s+18\s+\+",RegexOptions.IgnoreCase|RegexOptions.CultureInvariant);
    static readonly Regex Badge=new(@"🔞|(?<!\d)18\s*\+(?!\s*(?:\(?\s*\d|\(?\s*\p{L}\s*[=+*/×−-]))");
    static readonly Regex Words=new(@"[\p{L}\p{N}]+");
    static readonly Regex Clauses=new(@"[.!?;\n\r…]+");
    static readonly Regex Marks=new(@"[\p{L}\p{N}]+|🔞|🍑|🍆|💦");
    static readonly Regex Draft=new(@"(?<![\p{L}\d@._-])(?:tg://|(?:https?://)?(?:www\.)?(?:t\.me|telegram\.(?:me|org|dog))(?::\d+)?/)[^\s?#]*[?#](?=(?:[^\s#]*&)?(?:text|message|draft)=)",RegexOptions.IgnoreCase|RegexOptions.CultureInvariant);
    static readonly Regex Link=new(@"(?<![\p{L}\d@._-])(?:tg://\S+|(?:https?://)?(?:[\p{L}\d-]+\.)+[\p{L}]{2,}(?::\d{1,5})?(?:[/?#][^\s]*)?)",RegexOptions.IgnoreCase|RegexOptions.CultureInvariant);
    static readonly Regex AdultHost=new(@"(?<![\p{L}\d_-])(?:storyengine\.live|betterwaifu\.(?:art|com))(?![\p{L}\d._-])");
    static readonly Regex Lesson=new(@"\b(?:лекци[яийею]|семинар[а-я]*|урок[а-я]*|курс(?:ы|ов|ах|а)?|обучени[еяи]|просвещени[еяи]|медицин[а-я]*)\b");
    static readonly Regex Audience=new(@"\bдля\s+взрослых\s+18\s*\+(?!\s*\d)");
    static readonly Regex FilmLabel=new(@"^фильмы?(?:\s+(?:дня|недели|месяца|года))?[.!?]?$",RegexOptions.IgnoreCase|RegexOptions.CultureInvariant);

    static string Normalize(string value) {
        int limit=Math.Min(value.Length,4096);
        if(limit>0 && char.IsHighSurrogate(value[limit-1]))limit--;
        var clean=Invisible.Replace(value[..limit].Normalize(NormalizationForm.FormKC),"");
        return Chapter.Replace(clean,"$1 18 ");
    }

    static string Prose(string raw) {
        string text=Normalize(raw);
        var draft=Draft.Match(text);
        if(draft.Success)text=text[..(draft.Index+draft.Length-1)];
        return Link.Replace(text,m=> {
            int cut=m.Value.IndexOfAny(['?','#']);
            return cut<0?m.Value:m.Value[..cut];
        });
    }

    internal static bool OnlyAge(string raw) {
        var line=Normalize(raw).Trim();
        var m=Badge.Match(line);
        return m.Success && m.Length==line.Length;
    }

    // The global query stays in this process, even when the ordinary policy is inconclusive.
    internal static bool Query(string raw) {
        // A live edit can be a prefix of an ordinary word. Never run the prefix dictionary here.
        var text=Prose(raw).ToLowerInvariant();
        return AdultHost.IsMatch(text) || Explicit(text) || Policy.Decide(text,false,editing:true)==true;
    }

    internal static bool? Decide(string raw,bool title,out string forModel) {
        string prose=Prose(raw);
        forModel="";
        if(title && (Badge.IsMatch(prose)||TelegramSearch.Known(prose)))return true;
        string text=prose.ToLowerInvariant();
        if(AdultHost.IsMatch(text)||Explicit(text))return true;
        bool lesson=!title && Audience.IsMatch(text) && Lesson.IsMatch(text);
        bool? ordinary=Policy.Decide(prose,lesson);
        if(ordinary!=null)return ordinary;
        // A bare film label scores above the model threshold even without other evidence.
        forModel=Badge.Replace(Link.Replace(prose," ")," ").Trim();
        if(forModel.Length<3 || !forModel.Any(char.IsLetter) || FilmLabel.IsMatch(forModel))return false;
        return null;
    }

    static string Fold(string input) {
        var folded=new StringBuilder(input.Length);
        foreach(char c in input)folded.Append(c switch {
            '0' or 'о'=>'o', '3' or 'е' or 'э'=>'e','1' or 'і'=>'i','4' or 'а'=>'a','5'=>'s',
            'с'=>'c','р'=>'p','х'=>'x','т'=>'t','к'=>'k','м'=>'m','н'=>'n','и'=>'u','у'=>'y',_=>c
        });
        return folded.ToString();
    }
    static HashSet<string> Cues(params string[] values)=>values.Select(Fold).ToHashSet(StringComparer.Ordinal);
    static readonly HashSet<string> Strong=Cues("порно","порнуха","порнушка","эротика","эротические","эротический",
        "эротичное","нюдсы","нюдс","нюдесы","обнажёнка","обнаженка","хентай","porn","porno","hentai",
        "nsfw","nudes","sextape","onlyfans","rule34");
    static readonly HashSet<string> Roots=Cues("порно","порнограф","эротич","pornhub","pornvideo","pornography");
    static readonly HashSet<string> Suggestive=Cues("приват","приватка","приваты","слив","сливы","сливчики",
        "интим","интимные","ню","нюд","эро","хент","leaks","leaked","uncensored");
    static readonly HashSet<string> Modifiers=Cues("горячие","горячий","горячая","откровенные","откровенный","hot");
    static readonly HashSet<string> Drains=Cues("слив","сливы","leaks","leaked");
    static readonly HashSet<string> Ordinary=Cues("вод","данн","баз","информац","топлив","раковин","сад","урожа","труб");
    static readonly string[] Uncensored=[Fold("без"),Fold("цензуры")];

    static bool Context(string clause) {
        var tokens=Marks.Matches(Badge.Replace(clause,"🔞")).Select(m=>Fold(m.Value)).ToArray();
        if(tokens.Contains("🔞") && tokens.Where(t=>t!="🔞").SequenceEqual(Uncensored))return true;
        for(int i=0;i<tokens.Length;i++) {
            var cue=tokens[i];
            if(cue!="🔞" && !Suggestive.Contains(cue))continue;
            var near=tokens[Math.Max(0,i-3)..Math.Min(tokens.Length,i+4)];
            if(Drains.Contains(cue) && near.Any(t=>Ordinary.Any(p=>t.StartsWith(p,StringComparison.Ordinal))))continue;
            bool pair=near.Contains("💦") && (near.Contains("🍑")||near.Contains("🍆"));
            if(pair || (cue!="🔞" && (near.Contains("🔞") || near.Any(Modifiers.Contains))))return true;
        }
        return false;
    }

    static bool Explicit(string text) {
        string[] words=Words.Matches(text).Select(m=>Fold(m.Value)).ToArray();
        for(int i=0;i<words.Length;i++) {
            var word=words[i];
            if(Strong.Contains(word)||Roots.Any(p=>word.StartsWith(p,StringComparison.Ordinal)))return true;
            if(word.Length>8)continue;
            string joined=word;
            for(int j=i-1;j>=Math.Max(0,i-8);j--) {
                if(words[j].Length+joined.Length>12)break;
                joined=words[j]+joined;
                if(Strong.Contains(joined))return true;
            }
        }
        return (Badge.IsMatch(text)||words.Any(Suggestive.Contains)) && Clauses.Split(text).Any(Context);
    }
}
