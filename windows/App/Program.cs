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
            using var signIn = new SignInForm(cloud);
            if (signIn.ShowDialog() != DialogResult.OK) return;
            store.Session = cloud.Session;
            if (!emulator) StartWithWindows();
        }
        var words = WordList.Parse(File.ReadAllText(Path.Combine(AppContext.BaseDirectory, "default.csv")));
        Application.Run(new Tray(cloud, store, new MonitorLoop(cloud, store, new Matcher(words))));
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
    private readonly ToolStripMenuItem pause = new();
    private readonly CancellationTokenSource stop = new();
    private readonly Cloud cloud;
    private readonly Store store;
    private readonly MonitorLoop monitor;

    public Tray(Cloud cloud, Store store, MonitorLoop monitor)
    {
        (this.cloud, this.store, this.monitor) = (cloud, store, monitor);
        var menu = new ContextMenuStrip();
        pause.Click += async (_, _) => await TogglePause();
        menu.Items.AddRange(new ToolStripItem[]
        {
            status, new ToolStripSeparator(), pause,
            new ToolStripMenuItem("Invite a partner…", null, async (_, _) => await Invite()),
            new ToolStripMenuItem("Sign out…", null, async (_, _) => await SignOut()),
            new ToolStripMenuItem("Quit…", null, async (_, _) => await Quit()),
        });
        icon = new NotifyIcon { Icon = SystemIcons.Shield, ContextMenuStrip = menu, Visible = true };
        monitor.Detected += _ => menu.BeginInvoke(() => icon.ShowBalloonTip(
            4000, "Flagged word recorded", "It was added to the record your partner can see.", ToolTipIcon.Info));
        SystemEvents.PowerModeChanged += OnPower;
        SystemEvents.SessionEnding += OnSessionEnding;
        _ = menu.Handle; // needed for BeginInvoke before the menu is first opened
        Show();
        _ = Task.Run(() => monitor.Run(stop.Token));
    }

    private void Show()
    {
        status.Text = store.Paused ? "Monitoring is paused" : $"Monitoring is on ({cloud.Session!.Email})";
        pause.Text = store.Paused ? "Resume monitoring" : "Pause monitoring…";
        icon.Text = store.Paused ? "StayAccountable: paused" : "StayAccountable: monitoring";
        icon.Icon = store.Paused ? SystemIcons.Warning : SystemIcons.Shield;
    }

    private static bool Confirm(string question) =>
        MessageBox.Show(question, "StayAccountable", MessageBoxButtons.OKCancel, MessageBoxIcon.Question) == DialogResult.OK;

    private async Task TogglePause()
    {
        if (!store.Paused && !Confirm("Your partner will be told that you paused monitoring.")) return;
        store.Paused = !store.Paused;
        Show();
        await monitor.Report(store.Paused ? "paused" : "monitoring");
    }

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
    public SignInForm(Cloud cloud)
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
        var create = new LinkLabel { Text = "Create an account instead", AutoSize = true };
        var error = new Label { AutoSize = true, MaximumSize = new Size(320, 0), ForeColor = Color.Firebrick };
        panel.Controls.AddRange(new Control[]
        {
            new Label
            {
                AutoSize = true, MaximumSize = new Size(320, 0), Margin = new Padding(3, 0, 3, 16),
                Text = "While you are signed in, StayAccountable reads the text of the window in front. When a listed word " +
                       "appears it records the word, the program and the time, and your partner can see that record. " +
                       "Other screen text is not stored or sent.",
            },
            email, password, signIn, create, error,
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
}
