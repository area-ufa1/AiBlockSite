using System;
using System.Diagnostics;
using System.Runtime.InteropServices;
using System.Security.Principal;
using System.Security.Cryptography.X509Certificates;
using Microsoft.Win32.SafeHandles;

// Query the file, never inspect the client's memory.
static class Binding {
    [DllImport("advapi32.dll",SetLastError=true)]
    static extern bool OpenProcessToken(IntPtr process,uint access,out IntPtr token);
    [DllImport("kernel32.dll")] static extern bool CloseHandle(IntPtr handle);
    public static bool Mine(Process p) {
        IntPtr token;
        if (!OpenProcessToken(p.Handle,8,out token)) return false;
        try {
            using(var id=new WindowsIdentity(token))
            using(var current=WindowsIdentity.GetCurrent())
                return current.User.Equals(id.User);
        } finally { CloseHandle(token); }
    }
    [StructLayout(LayoutKind.Sequential,CharSet=CharSet.Unicode)]
    struct FileInfo {
        public uint Size;
        public string Path;
        public IntPtr Handle, Subject;
    }
    [StructLayout(LayoutKind.Sequential)]
    struct Trust {
        public uint Size;
        public IntPtr Policy, Client;
        public uint UI, Revoke, Choice;
        public IntPtr File;
        public uint Action;
        public IntPtr State, Url;
        public uint Flags, Context;
        public IntPtr Signature;
    }
    [DllImport("wintrust.dll",ExactSpelling=true)]
    static extern int WinVerifyTrust(IntPtr hwnd,ref Guid action,ref Trust data);
    public static bool Signed(string path) {
        using(var cert=new X509Certificate2(X509Certificate.CreateFromSignedFile(path))) {
            if (!String.Equals(cert.GetNameInfo(X509NameType.SimpleName,false),"Roblox Corporation",StringComparison.OrdinalIgnoreCase)) return false;
        }
        var action=new Guid("00AAC56B-CD44-11d0-8CC2-00C04FC295EE");
        var info=new FileInfo { Size=(uint)Marshal.SizeOf(typeof(FileInfo)),Path=path };
        var data=new Trust { Size=(uint)Marshal.SizeOf(typeof(Trust)),UI=2,Choice=1,Flags=0x1000,File=Marshal.AllocHGlobal((int)info.Size) };
        try {
            Marshal.StructureToPtr(info,data.File,false);
            return WinVerifyTrust(new IntPtr(-1),ref action,ref data)==0;
        } finally {
            Marshal.DestroyStructure(data.File,typeof(FileInfo));
            Marshal.FreeHGlobal(data.File);
        }
    }

    [StructLayout(LayoutKind.Sequential)]
    struct Status { public IntPtr Code, Information; }
    [DllImport("ntdll.dll")]
    static extern int NtQueryInformationFile(SafeFileHandle file,out Status status,IntPtr data,int size,int infoClass);
    public static bool Held(SafeFileHandle file,int pid) {
        const int size=8192;
        IntPtr buf=Marshal.AllocHGlobal(size);
        try {
            Status io;
            // FileProcessIdsUsingFileInformation. Refuse an unsupported or truncated answer.
            if (NtQueryInformationFile(file,out io,buf,size,47)!=0) return false;
            int n=Marshal.ReadInt32(buf);
            if (n<=0 || n>=size/IntPtr.Size || io.Information.ToInt64()<(n+1)*IntPtr.Size) return false;
            for(int i=1;i<=n;i++) if (Marshal.ReadIntPtr(buf,i*IntPtr.Size).ToInt64()==pid) return true;
            return false;
        } finally { Marshal.FreeHGlobal(buf); }
    }
}
