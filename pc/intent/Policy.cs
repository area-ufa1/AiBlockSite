using System;
using System.IO;
using System.Linq;
using System.Text;
using System.Text.RegularExpressions;

internal static class Policy {
    static readonly string[] words=File.ReadLines(Path.Combine(AppContext.BaseDirectory,"keywords.txt"))
        .Select(x=>x.Trim().ToLowerInvariant()).Where(x=>x.Length>0 && x[0]!='#').ToArray();
    static readonly Regex clean=new(@"[^\p{L}\p{N}]+");
    // Match spaced spellings from a word boundary before compacting the input.
    static readonly Regex anime=new(@"[аa][нn][иi][мm][еэe3]|アニメ|(?:^| )(?:[аa] ?[нn] ?[иi] ?[мm] ?[еэe3]|(?:хент|hent)(?: |$))");
    static readonly Regex sensitive=new(@"(мокр(ая|ые|ую|ой)|влажн(ая|ые|ую|ой)|тян(ка|ки|очка)?)(кис(ка|ки|ку|ок|очка|очки)|пис(ечк|ьк|ю|к)|эр[оа])|(хент|хентай|эр[оа]|hent|ero)(манг|тгк|mang|tgk)|storyengine|стори(эн|ен)джин|хентай|hentai|porn(o|hub)|nsfw");
    static readonly Regex embedded=new(@"порн[оа]");
    static readonly Regex neutral=new(@"^(половое (воспитание|просвещение)|анемия|женское здоровье|консультация гинеколога|женская анатомия|анатомия половых органов|гинекология учебник|клиника гинекологии|манга|новости|музыка для работы|разработка игры roblox|хендай)( тгк| телеграм)?$");
    static readonly Regex animal=new(@"^(как (высушить|помыть|искупать) )?(мокрая |мокрую )?(кошка|кошку|котенка|котенок|киска|киску)( после (дождя|купания|ванны))?$");
    public static bool? Decide(string raw) => Decide(raw,false);
    internal static bool? Decide(string raw,bool educationalRating,bool editing=false) {
        if(raw.Length>4096) raw=raw[..4096];
        var normalized=Regex.Replace(raw.Normalize(NormalizationForm.FormKC).ToLowerInvariant().Replace('ё','е'),@"[\p{Cf}\p{Mn}]","");
        var text=clean.Replace(normalized," ").Trim();
        if(text.Length==0 || neutral.IsMatch(text) || animal.IsMatch(text)) return false;
        if(anime.IsMatch(text)) return true;
        var compact=text.Replace(" ","");
        var folded=new StringBuilder();
        const string latin="abcehkmoptxy03",sim="авсенкмортхуоз";
        foreach(char c in compact) { int i=latin.IndexOf(c); folded.Append(i<0?c:sim[i]); }
        if(Regex.IsMatch(normalized,@"(?:18\s*\+\s*(?:хент|эрот|hent)|(?:хент|эрот|hent)\s*18\s*\+)")) return true;
        if(sensitive.IsMatch(compact)||sensitive.IsMatch(folded.ToString())) return true;
        if(editing)return false;
        if(embedded.IsMatch(compact)||embedded.IsMatch(folded.ToString()))return true;
        var parts=text.Split(' ');
        foreach(string w in words) {
            if(educationalRating && w=="для взрослых 18")continue;
            if(!text.Contains(w.Split(' ')[0],StringComparison.Ordinal)) continue;
            var pattern=w.Split(' ',StringSplitOptions.RemoveEmptyEntries);
            for(int i=0;i+pattern.Length<=parts.Length;i++) {
                int j=0;
                while(j<pattern.Length && parts[i+j].StartsWith(pattern[j],StringComparison.Ordinal)) j++;
                if(j==pattern.Length) return true;
            }
        }
        if((parts.Length==1 && text.Length<=5) || !text.Any(char.IsLetter)) return false;
        return null;
    }
}
