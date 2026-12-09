using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.IO;
using System.IO.Compression;
using System.Reflection;
using System.Text;
using System.Threading.Tasks;
using System.Windows.Forms;

[assembly: AssemblyTitle("Tailscale中文版 / TailscaleZH 安装程序")]
[assembly: AssemblyDescription("当前用户中文外壳安装程序；不含官方 VPN 后台或驱动")]
[assembly: AssemblyCompany("1TaxChina")]
[assembly: AssemblyProduct("TailscaleZH")]
[assembly: AssemblyCopyright("Copyright (c) 2026 1TaxChina")]
[assembly: AssemblyVersion("1.0.6.0")]
[assembly: AssemblyFileVersion("1.0.6.0")]
[assembly: AssemblyInformationalVersion("1.0.6")]

internal static class SetupBootstrap
{
    private static readonly string[] Files = {
        "TailscaleZH.exe", "setup.ps1", "uninstall.cmd",
        "LICENSE", "README.md", "THIRD_PARTY_NOTICES.txt"
    };

    // Public /verify mode validates/extracts the embedded payload and removes it.
    // It never runs setup.ps1, displays a window, or writes user integrations.
    [STAThread]
    private static int Main(string[] args)
    {
        bool verify = args.Length == 1 && args[0] == "/verify";
        if (args.Length != 0 && !verify) return 2;
        string stage = null;
        bool created = false;
        string error = null;
        try
        {
            stage = Path.Combine(Path.GetTempPath(), "TailscaleZH-setup-" + Guid.NewGuid().ToString("N"));
            if (Directory.Exists(stage) || File.Exists(stage)) throw new IOException("临时路径已被占用。");
            AssertNoLinks(Path.GetDirectoryName(stage));
            Directory.CreateDirectory(stage);
            created = true;
            Extract(stage);
            if (!verify) Install(stage);
        }
        catch (Exception ex) { error = ex.Message; }
        finally
        {
            if (created && Directory.Exists(stage))
            {
                try { Cleanup(stage); }
                catch (Exception ex) { error = (error == null ? "" : error + Environment.NewLine) + "临时文件清理失败：" + stage + Environment.NewLine + ex.Message; }
            }
        }
        if (verify) return error == null ? 0 : 1;
        if (error != null)
        {
            MessageBox.Show("安装失败：" + error, "TailscaleZH 安装程序", MessageBoxButtons.OK, MessageBoxIcon.Error);
            return 1;
        }
        MessageBox.Show("Tailscale中文版 / TailscaleZH 1.0.6 中文外壳已安装。\n\n本包不含官方 VPN 后台或驱动；复用已有官方 Tailscale 服务，不更改其状态。若尚未安装官方客户端，请访问 https://tailscale.com/download/windows 。\n\n应用未自动启动，请从桌面或开始菜单手动打开。", "TailscaleZH 安装程序", MessageBoxButtons.OK, MessageBoxIcon.Information);
        return 0;
    }

    private static void AssertNoLinks(string path)
    {
        for (DirectoryInfo item = new DirectoryInfo(path); item != null; item = item.Parent)
            if (item.Exists && (item.Attributes & FileAttributes.ReparsePoint) != 0)
                throw new IOException("拒绝临时路径中的链接：" + item.FullName);
    }

    private static void Extract(string stage)
    {
        var seen = new HashSet<string>(StringComparer.Ordinal);
        long total = 0;
        const long maximum = 256L * 1024 * 1024;
        string prefix = Path.GetFullPath(stage) + Path.DirectorySeparatorChar;
        using (Stream source = Assembly.GetExecutingAssembly().GetManifestResourceStream("payload.zip"))
        {
            if (source == null) throw new IOException("缺少内嵌安装载荷。");
            using (var archive = new ZipArchive(source, ZipArchiveMode.Read))
            {
                foreach (ZipArchiveEntry entry in archive.Entries)
                {
                    // Exact names only: no directories, aliases, duplicates or traversal.
                    if (Array.IndexOf(Files, entry.FullName) < 0 || !seen.Add(entry.FullName) || entry.Length == 0 || entry.Length > maximum)
                        throw new IOException("安装载荷含未知、重复、空或超大文件：" + entry.FullName);
                    total += entry.Length;
                    if (total > maximum) throw new IOException("安装载荷解压总大小超过 256 MiB。");
                    string destination = Path.GetFullPath(Path.Combine(stage, entry.FullName));
                    if (!destination.StartsWith(prefix, StringComparison.OrdinalIgnoreCase))
                        throw new IOException("安装载荷路径越界。");
                    using (Stream input = entry.Open())
                    using (var output = new FileStream(destination, FileMode.CreateNew, FileAccess.Write))
                    {
                        byte[] buffer = new byte[81920];
                        long written = 0;
                        int read;
                        while ((read = input.Read(buffer, 0, buffer.Length)) != 0)
                        {
                            written += read;
                            if (written > entry.Length || written > maximum) throw new IOException("安装载荷实际大小与清单不符。");
                            output.Write(buffer, 0, read);
                        }
                        if (written != entry.Length) throw new IOException("安装载荷文件长度不符。");
                    }
                }
            }
        }
        if (seen.Count != Files.Length) throw new IOException("安装载荷文件不完整。");
    }

    private static void Install(string stage)
    {
        string system = Environment.GetFolderPath(Environment.SpecialFolder.System);
        var info = new ProcessStartInfo(Path.Combine(system, @"WindowsPowerShell\v1.0\powershell.exe"));
        info.Arguments = "-NoProfile -NonInteractive -ExecutionPolicy Bypass -File \"" + Path.Combine(stage, "setup.ps1") + "\" -Action Install";
        info.UseShellExecute = false;
        info.CreateNoWindow = true;
        info.WorkingDirectory = stage;
        info.RedirectStandardOutput = true;
        info.RedirectStandardError = true;
        using (Process child = Process.Start(info))
        {
            // Drain both streams concurrently so verbose PowerShell errors cannot deadlock.
            Task<string> output = child.StandardOutput.ReadToEndAsync();
            Task<string> errors = child.StandardError.ReadToEndAsync();
            child.WaitForExit();
            Task.WaitAll(output, errors);
            if (child.ExitCode != 0)
                throw new IOException("PowerShell 退出码 " + child.ExitCode + Environment.NewLine + errors.Result + output.Result);
        }
    }

    private static void Cleanup(string stage)
    {
        AssertNoLinks(stage);
        foreach (string file in Directory.GetFiles(stage))
        {
            if (Array.IndexOf(Files, Path.GetFileName(file)) < 0 || (File.GetAttributes(file) & FileAttributes.ReparsePoint) != 0)
                throw new IOException("临时目录含未知文件或链接，保留供检查。");
        }
        if (Directory.GetDirectories(stage).Length != 0) throw new IOException("临时目录出现未知子目录，保留供检查。");
        foreach (string file in Directory.GetFiles(stage)) File.Delete(file);
        Directory.Delete(stage, false);
    }
}
