using System.Diagnostics;
using System.IO;
using System.Net.Http;
using Microsoft.Win32;
using StayAccountable.Engine;

namespace StayAccountable.Client;

public static class Program
{
    [STAThread]
    public static void Main(string[] args)
    {
        using var single = new Mutex(true, "StayAccountable", out var first);
        if (!first) return;
        ApplicationConfiguration.Initialize();

        var emulator = args.Contains("--emulator");
        var config = LoadConfig(emulator);
        if (config == null)
        {
            MessageBox.Show("google-services.json is missing from the program folder.", "StayAccountable");
            return;
        }
        var folder = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData),
            emulator ? "StayAccountable-emulator" : "StayAccountable");
        var store = new Store(folder);
        var cloud = new Cloud(config, store.Session);
        if (cloud.Session == null)
        {
            using var signIn = new SignInForm(cloud, config.WebUrl);
            if (signIn.ShowDialog() != DialogResult.OK) return;
            store.Session = cloud.Session;
            if (!emulator) StartWithWindows();
        }
        var words = WordList.Parse(File.ReadAllText(Path.Combine(AppContext.BaseDirectory, "default.csv")));
        Application.Run(new Tray(cloud, store, new MonitorLoop(cloud, store, words)));
    }

    private static FirebaseConfig? LoadConfig(bool emulator)
    {
        if (emulator) return FirebaseConfig.Emulator("stayaccountable-4830c");
        var file = Path.Combine(AppContext.BaseDirectory, "google-services.json");
        return File.Exists(file) ? FirebaseConfig.FromGoogleServices(File.ReadAllText(file)) : null;
    }

    private static void StartWithWindows()
    {
        using var run = Registry.CurrentUser.CreateSubKey(@"Software\Microsoft\Windows\CurrentVersion\Run");
        run.SetValue("StayAccountable", $"\"{Environment.ProcessPath}\"");
    }
}

/// <summary>The tray icon and its menu; monitoring runs behind it.</summary>
internal class Tray : ApplicationContext
{
    private readonly NotifyIcon icon;
    private readonly ToolStripMenuItem status = new() { Enabled = false };
    private readonly CancellationTokenSource stop = new();
    private readonly Cloud cloud;
    private readonly Store store;
    private readonly MonitorLoop monitor;

    public Tray(Cloud cloud, Store store, MonitorLoop monitor)
    {
        (this.cloud, this.store, this.monitor) = (cloud, store, monitor);
        var menu = new ContextMenuStrip();
        menu.Items.AddRange(new ToolStripItem[]
        {
            status, new ToolStripSeparator(),
            new ToolStripMenuItem("Invite a partner…", null, async (_, _) => await Invite()),
            new ToolStripMenuItem("Sign out…", null, async (_, _) => await SignOut()),
            new ToolStripMenuItem("Quit…", null, async (_, _) => await Quit()),
        });
        icon = new NotifyIcon { Icon = SystemIcons.Shield, ContextMenuStrip = menu, Visible = true };
        SystemEvents.PowerModeChanged += OnPower;
        SystemEvents.SessionEnding += OnSessionEnding;
        _ = menu.Handle; // needed for BeginInvoke before the menu is first opened
        Show();
        _ = Task.Run(() => monitor.Run(stop.Token));
        _ = CheckModels();
    }

    private void Show()
    {
        status.Text = $"Monitoring is on ({cloud.Session!.Email})";
        icon.Text = "StayAccountable: monitoring";
        icon.Icon = SystemIcons.Shield;
    }

    /// <summary>Without the models words are still recorded, so this is said rather than left to fail quietly.</summary>
    private async Task CheckModels()
    {
        var problem = await Task.Run(MonitorLoop.ModelProblem);
        if (problem == null) return;
        status.Text = "Words only: pictures and context cannot be checked";
        icon.Icon = SystemIcons.Warning;
        MessageBox.Show("Pictures and the words around a match cannot be checked on this computer. Install the Microsoft " +
            $"Visual C++ Redistributable (x64) from https://aka.ms/vs/17/release/vc_redist.x64.exe and start StayAccountable again.\n\n{problem}",
            "StayAccountable", MessageBoxButtons.OK, MessageBoxIcon.Warning);
    }

    private static bool Confirm(string question) =>
        MessageBox.Show(question, "StayAccountable", MessageBoxButtons.OKCancel, MessageBoxIcon.Question) == DialogResult.OK;

    private async Task Invite()
    {
        try
        {
            var code = await cloud.CreateInvite();
            Clipboard.SetText(code);
            MessageBox.Show($"Give your partner this code: {code}\n\nIt is copied to the clipboard and works for 48 hours. " +
                "They enter it in the StayAccountable phone app under Partner.", "StayAccountable");
        }
        catch (Exception e) when (e is HttpRequestException or TaskCanceledException or CloudException)
        {
            MessageBox.Show($"That did not work: {e.Message}", "StayAccountable");
        }
    }

    private async Task SignOut()
    {
        if (!Confirm("Monitoring stops on this computer and your partner will be told.")) return;
        await monitor.Report("signed_out");
        if (!monitor.EverythingSent)
        {
            MessageBox.Show("No connection, so your partner cannot be told yet. Try again when you are online.", "StayAccountable");
            return;
        }
        store.Session = null;
        Close();
    }

    private async Task Quit()
    {
        if (!Confirm("Your partner will be told that monitoring was stopped.")) return;
        await monitor.Report("service_stopped");
        Close();
    }

    private async void OnPower(object sender, PowerModeChangedEventArgs e)
    {
        if (e.Mode == PowerModes.Suspend) await monitor.GoingToSleep();
        else if (e.Mode == PowerModes.Resume) await monitor.WokeUp();
    }

    private void OnSessionEnding(object sender, SessionEndingEventArgs e) =>
        Task.Run(monitor.GoingToSleep).Wait(TimeSpan.FromSeconds(3));

    private void Close()
    {
        stop.Cancel();
        SystemEvents.PowerModeChanged -= OnPower;
        SystemEvents.SessionEnding -= OnSessionEnding;
        icon.Visible = false;
        ExitThread();
    }
}

internal class SignInForm : Form
{
    public SignInForm(Cloud cloud, string webUrl)
    {
        Text = "StayAccountable";
        AutoSize = true;
        AutoSizeMode = AutoSizeMode.GrowAndShrink;
        FormBorderStyle = FormBorderStyle.FixedDialog;
        StartPosition = FormStartPosition.CenterScreen;
        Font = new Font("Segoe UI", 10);
        MaximizeBox = false;

        var panel = new FlowLayoutPanel { FlowDirection = FlowDirection.TopDown, AutoSize = true, Padding = new Padding(20) };
        var email = new TextBox { Width = 320, PlaceholderText = "Email" };
        var password = new TextBox { Width = 320, PlaceholderText = "Password", UseSystemPasswordChar = true };
        var signIn = new Button { Text = "Sign in", Width = 320, Height = 36 };
        var google = new Button { Text = "Sign in with Google", Width = 320, Height = 36 };
        var create = new LinkLabel { Text = "Create an account instead", AutoSize = true };
        var error = new Label { AutoSize = true, MaximumSize = new Size(320, 0), ForeColor = Color.Firebrick };
        panel.Controls.AddRange(new Control[]
        {
            new Label
            {
                AutoSize = true, MaximumSize = new Size(320, 0), Margin = new Padding(3, 0, 3, 16),
                Text = "While you are signed in, StayAccountable reads the text of the window in front and checks a picture " +
                       "of it for explicit images, all on this computer. When a listed word or such an image appears it " +
                       "records the word, a few words around it, the program and the time, and your partner can see that record. " +
                       "Pictures are never saved or sent. A flagged picture keeps one short line of its screen's text; other screen text is not stored or sent. Password managers and banks are left alone.",
            },
            google, email, password, signIn, create, error,
        });
        Controls.Add(panel);
        AcceptButton = signIn;

        var creating = false;
        create.Click += (_, _) =>
        {
            creating = !creating;
            signIn.Text = creating ? "Create account" : "Sign in";
            create.Text = creating ? "I already have an account" : "Create an account instead";
        };
        var closed = new CancellationTokenSource(TimeSpan.FromMinutes(30));
        FormClosed += (_, _) => closed.Cancel();
        CancellationTokenSource? waiting = null;
        google.Click += async (_, _) =>
        {
            // A second click opens the browser again and gives up on the first.
            waiting?.Cancel();
            var attempt = waiting = CancellationTokenSource.CreateLinkedTokenSource(closed.Token);
            error.Text = "";
            try
            {
                using var loopback = new Loopback(webUrl);
                var token = loopback.Token(attempt.Token);
                Process.Start(new ProcessStartInfo(loopback.Page.AbsoluteUri) { UseShellExecute = true });
                if (await WithGoogle(cloud, await token)) DialogResult = DialogResult.OK;
            }
            catch (OperationCanceledException) { }
            catch (Exception e) when (e is HttpRequestException or CloudException or System.ComponentModel.Win32Exception or System.Net.HttpListenerException)
            {
                error.Text = e.Message;
            }
        };
        signIn.Click += async (_, _) =>
        {
            signIn.Enabled = false;
            error.Text = "";
            try
            {
                if (creating) await cloud.SignUp(email.Text.Trim(), password.Text);
                else await cloud.SignIn(email.Text.Trim(), password.Text);
                DialogResult = DialogResult.OK;
            }
            catch (Exception e) when (e is HttpRequestException or TaskCanceledException or CloudException)
            {
                error.Text = e.Message;
                signIn.Enabled = true;
            }
        };
    }

    /** Signs in with Google, joining or keeping an email account's password as the phone app does. */
    private async Task<bool> WithGoogle(Cloud cloud, string token)
    {
        Activate();
        try { await cloud.SignInWithGoogle(token); }
        catch (PasswordNeeded needed)
        {
            var password = AskPassword("Join your accounts", $"{needed.Email} already has a password. Enter it to add Google to that account.", "Join");
            if (password == null) return false;
            await cloud.LinkGoogle(needed.Email, password, token);
        }
        if (!await cloud.PasswordWasDropped()) return true;
        while (true)
        {
            var password = AskPassword("Keep your password?",
                $"{cloud.Session!.Email} now signs in with Google. Enter a password to keep signing in with it too.", "Keep password");
            if (password == null)
            {
                await cloud.ForgetPassword();
                return true;
            }
            try
            {
                await cloud.KeepPassword(password);
                return true;
            }
            catch (CloudException e) { MessageBox.Show(this, e.Message, "StayAccountable"); }
        }
    }

    private string? AskPassword(string title, string message, string action)
    {
        using var ask = new Form
        {
            Text = title, AutoSize = true, AutoSizeMode = AutoSizeMode.GrowAndShrink, FormBorderStyle = FormBorderStyle.FixedDialog,
            StartPosition = FormStartPosition.CenterParent, Font = Font, MaximizeBox = false, MinimizeBox = false,
        };
        var panel = new FlowLayoutPanel { FlowDirection = FlowDirection.TopDown, AutoSize = true, Padding = new Padding(20) };
        var box = new TextBox { Width = 320, PlaceholderText = "Password (6 or more characters)", UseSystemPasswordChar = true };
        var yes = new Button { Text = action, Width = 320, Height = 36, DialogResult = DialogResult.OK, Enabled = false };
        var no = new Button { Text = "Not now", Width = 320, Height = 36, DialogResult = DialogResult.Cancel };
        box.TextChanged += (_, _) => yes.Enabled = box.Text.Length >= 6;
        panel.Controls.AddRange(new Control[] { new Label { AutoSize = true, MaximumSize = new Size(320, 0), Text = message }, box, yes, no });
        ask.Controls.Add(panel);
        ask.AcceptButton = yes;
        ask.CancelButton = no;
        return ask.ShowDialog(this) == DialogResult.OK ? box.Text : null;
    }
}
