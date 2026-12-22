# DreamCAST TV for Windows (early desktop build)

This is a **native WPF desktop starter**, separate from the Swift and Android TV apps. The first build includes Xtream Codes authentication, category/channel browsing, channel search, and live TV playback through LibVLCSharp. It does **not** yet have feature parity with iOS, tvOS, and Android TV.

## Requirements

- Windows 10 or 11, x64
- .NET 8 SDK to build locally; the published app is self-contained
- A lawful, working Xtream Codes playlist account

## Build and run

From the repository root, on Windows:

```powershell
dotnet restore .\Windows\DreamCAST.TV.Windows\DreamCAST.TV.Windows.csproj
dotnet run --project .\Windows\DreamCAST.TV.Windows\DreamCAST.TV.Windows.csproj
```

For a shareable folder:

```powershell
dotnet publish .\Windows\DreamCAST.TV.Windows\DreamCAST.TV.Windows.csproj -c Release -r win-x64 --self-contained true -o .\dist\DreamCAST-TV-Windows
```

Run `DreamCAST.TV.exe` inside the publish folder. **Keep the other files alongside it**, including VLC binaries. The GitHub Actions workflow also builds and uploads this folder as an artifact. An MSI/MSIX installer is not part of this early build.

## Use

Enter the Xtream provider base URL, username, and password. Click **Connect Xtream Codes**. Select a group and double-click a channel or click **Play selected**. The **Full screen** control expands the app window without creating a second player.

The app does not store provider credentials on disk. The initial build uses the Xtream live TS endpoint; some providers may need an HLS or alternate stream mode.

## Next parity milestones

1. Saved providers from the existing server manager, with secure local credentials.
2. Cached XMLTV guide with now/next and six-hour playlist refresh.
3. SportsZone using the existing DreamCAST sports Worker API.
4. Movies, series, favorites, search, themes, and backup/restore.
5. Mini-player shared across tabs and seamless full-screen transitions.
6. Multi-view, decoding mode choice, keyboard/controller support, and About/Discord page.
7. Signed Windows installer and automated launch/playback tests.

No separate streaming service is provided by this project. Use content you have permission to stream.
