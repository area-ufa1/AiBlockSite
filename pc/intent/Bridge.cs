using System;
using System.Buffers.Binary;
using System.Diagnostics;
using System.IO;
using System.IO.Pipes;
using System.Linq;
using System.Runtime.InteropServices;
using System.Security.Principal;
using System.Text.Json;
using System.Threading;
using System.Threading.Tasks;
using Microsoft.Win32.SafeHandles;

static class Bridge {
    [DllImport("kernel32.dll")] static extern bool GetNamedPipeServerProcessId(SafePipeHandle pipe,out int pid);
    [DllImport("kernel32.dll")] static extern bool GetNamedPipeClientProcessId(SafePipeHandle pipe,out int pid);
    static bool Local(int pid) {
        using var p=Process.GetProcessById(pid);
        return string.Equals(p.MainModule?.FileName,Environment.ProcessPath,StringComparison.OrdinalIgnoreCase);
    }
    internal static string Name=>"TabGuardIntent-v1-"+WindowsIdentity.GetCurrent().User!.Value;
    internal static bool Valid(string[]? lines)=>lines is {Length:>0 and <=10} && lines.All(x=>x is {Length:>0 and <=4096});
    // Legacy browser searches use an array on the local pipe. Only a confirmed channel
    // sends an object with an explicit title, which can be empty on some public previews.
    internal static (bool block,bool ready) Dispatch(Evaluator evaluator,byte[] message) {
        using var packet=JsonDocument.Parse(message);
        var root=packet.RootElement;
        if(root.ValueKind==JsonValueKind.Array) {
            var lines=root.Deserialize<string[]>();
            return Valid(lines)?evaluator.Evaluate(lines!):(false,false);
        }
        if(root.ValueKind!=JsonValueKind.Object ||
           !root.TryGetProperty("telegramTitle",out var heading) || heading.ValueKind!=JsonValueKind.String ||
           heading.GetString() is not {Length:<=512} title ||
           !root.TryGetProperty("lines",out var parts) || parts.ValueKind!=JsonValueKind.Array)return (false,false);
        var rows=parts.Deserialize<string[]>();
        if(!Valid(rows))return (false,false);
        if(TelegramSearch.Known(rows![0]))return (true,true);
        return evaluator.EvaluateTelegram(title,rows);
    }

    static async Task<byte[]> Read(Stream s,CancellationToken ct){
        byte[] size=new byte[4];await s.ReadExactlyAsync(size,ct);
        var length=BinaryPrimitives.ReadInt32LittleEndian(size);
        if(length<=0||length>65536)throw new InvalidDataException();
        var bytes=new byte[length];await s.ReadExactlyAsync(bytes,ct);return bytes;
    }
    static async Task Write(Stream s,byte[] bytes,CancellationToken ct){
        await s.WriteAsync(BitConverter.GetBytes(bytes.Length),ct);
        await s.WriteAsync(bytes,ct);await s.FlushAsync(ct);
    }
    public static async Task Serve(Evaluator e,CancellationToken stop) {
        while(!stop.IsCancellationRequested){
            try{
                using var server=new NamedPipeServerStream(Name,PipeDirection.InOut,1,PipeTransmissionMode.Byte,
                    PipeOptions.Asynchronous|PipeOptions.CurrentUserOnly);
                await server.WaitForConnectionAsync(stop);
                if(!GetNamedPipeClientProcessId(server.SafePipeHandle,out int pid)||!Local(pid)) continue;
                using var timeout=new CancellationTokenSource(8000);
                var (block,ready)=Dispatch(e,await Read(server,timeout.Token));
                await Write(server,JsonSerializer.SerializeToUtf8Bytes(new {block,ready}),timeout.Token);
            }catch(OperationCanceledException)when(stop.IsCancellationRequested){return;}
            catch{await Task.Delay(100);}
        }
    }
    public static async Task<int> Native(string origin) {
        if(origin!="chrome-extension://"+File.ReadAllText(Path.Combine(AppContext.BaseDirectory,"extension.id")).Trim()+"/")return 2;
        using var timeout=new CancellationTokenSource(8000);
        var ct=timeout.Token;
        var message=await Read(Console.OpenStandardInput(),ct);
        using var envelope=JsonDocument.Parse(message);
        var request=envelope.RootElement.GetProperty("lines").Deserialize<string[]>();
        if(!Valid(request))return 3;
        using var p=new NamedPipeClientStream(".",Name,PipeDirection.InOut,PipeOptions.Asynchronous|PipeOptions.CurrentUserOnly);
        await p.ConnectAsync(2200,ct);
        if(!GetNamedPipeServerProcessId(p.SafePipeHandle,out int pid)||!Local(pid))return 4;
        if(envelope.RootElement.TryGetProperty("telegramTitle",out var heading)) {
            if(heading.ValueKind!=JsonValueKind.String || heading.GetString() is not {Length:<=512} title)return 3;
            await Write(p,JsonSerializer.SerializeToUtf8Bytes(new{lines=request,telegramTitle=title}),ct);
        }else await Write(p,JsonSerializer.SerializeToUtf8Bytes(request),ct);
        var result=await Read(p,ct);
        await Write(Console.OpenStandardOutput(),result,ct);
        if(request is ["проверка фильтра поиска"]) {
            using var response=JsonDocument.Parse(result);
            if(response.RootElement.GetProperty("ready").GetBoolean() && !response.RootElement.GetProperty("block").GetBoolean()) {
                using var signal=EventWaitHandle.OpenExisting(@"Local\TabGuardIntent.Verified."+WindowsIdentity.GetCurrent().User!.Value);
                signal.Set();
            }
        }
        return 0;
    }
}
