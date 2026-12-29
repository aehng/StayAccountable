namespace StayAccountable.Engine;

/// <summary>Programs and websites that are not read or pictured: passwords, banks and payments, as on the phone.</summary>
public static class Skips
{
    // Matched by the start of the process name.
    private static readonly string[] Programs =
        ["1password", "bitwarden", "keepass", "lastpass", "dashlane", "protonpass", "nordpass", "keeperpassword", "enpass", "roboform"];

    // The same list as Sites.kt.
    private static readonly string[] Banks =
    [
        "chase.com", "bankofamerica.com", "wellsfargo.com", "citi.com", "usbank.com", "pnc.com", "capitalone.com",
        "usaa.com", "ally.com", "navyfederal.org", "td.com", "truist.com", "macu.com", "americafirst.com",
        "americanexpress.com", "citibank.com", "discover.com", "schwab.com", "fidelity.com", "vanguard.com", "chime.com", "sofi.com",
        "robinhood.com", "coinbase.com", "paypal.com", "venmo.com", "bitwarden.com", "lastpass.com", "1password.com",
    ];

    public static bool Program(string name) => Programs.Any(p => name.StartsWith(p, StringComparison.OrdinalIgnoreCase));

    public static bool Site(string address) =>
        Uri.TryCreate(address, UriKind.Absolute, out var url) && url.Scheme is "http" or "https" &&
        Banks.Any(bank => url.Host == bank || url.Host.EndsWith("." + bank, StringComparison.Ordinal));
}
