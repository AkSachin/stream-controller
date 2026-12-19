using System;
using System.Diagnostics;
using System.IO;
using System.Reflection;
using System.Windows.Forms;

[assembly: AssemblyTitle("Stream Controller Setup")]
[assembly: AssemblyVersion("1.3.1.0")]

class Setup {
    [STAThread]
    static int Main(string[] args) {
        Application.EnableVisualStyles();
        const string title = "Stream Controller Setup";
        bool verify = args.Length == 1 && args[0] == "--verify";
        string folder = Path.Combine(Path.GetTempPath(), "StreamController-" + Guid.NewGuid().ToString("N"));
        try {
            if (!verify && MessageBox.Show("Install Stream Controller 1.3.1 for your Windows account?\n\nClose any open Stream Controller windows first. Setup will add a Start menu shortcut.", title, MessageBoxButtons.OKCancel, MessageBoxIcon.Information) != DialogResult.OK) return 1602;
            Directory.CreateDirectory(folder);
            string file = Path.Combine(folder, "StreamController.msi");
            using (var resource = Assembly.GetExecutingAssembly().GetManifestResourceStream("StreamController.msi"))
            using (var output = new FileStream(file, FileMode.CreateNew, FileAccess.Write))
                resource.CopyTo(output);
            if (verify) {
                using (var hash = System.Security.Cryptography.SHA256.Create())
                using (var input = File.OpenRead(file))
                    return BitConverter.ToString(hash.ComputeHash(input)).Replace("-", "") == "MSI_HASH" ? 0 : 1;
            }
            var info = new ProcessStartInfo(Path.Combine(Environment.SystemDirectory,"msiexec.exe"), "/i \"" + file + "\" /passive /norestart") {UseShellExecute=false};
            using (var installer = Process.Start(info)) {
                installer.WaitForExit();
                int code = installer.ExitCode;
                if (code != 0 && code != 3010) throw new Exception("Windows Installer returned " + code + ". Close the app and retry.");
            }
            if (MessageBox.Show("Stream Controller is installed. Open it now?", title, MessageBoxButtons.YesNo, MessageBoxIcon.Information) == DialogResult.Yes)
                Process.Start(Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), @"Programs\StreamController\StreamController.exe"));
            return 0;
        } catch (Exception ex) {
            if (!verify) MessageBox.Show(ex.Message, title, MessageBoxButtons.OK, MessageBoxIcon.Error);
            return 1;
        } finally {
            try { File.Delete(Path.Combine(folder,"StreamController.msi")); Directory.Delete(folder); } catch (IOException) { }
        }
    }
}
