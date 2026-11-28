# DreamCAST TV

<img src="Branding/DreamCAST-TV-2-logo.png" alt="DreamCAST TV" width="240">

DreamCAST TV is an open-source IPTV player for iPhone, iPad, and Apple TV. Connect your playlist to watch live channels, browse movies and series, or search across your library.

- Browse the TV guide while your channel plays in the mini-player.
- Open SportsZone to find fixtures, scores, highlights, and matching channels from your playlist.
- Pick a theme and back up your settings from the app.

## Apple apps

| Platform | Xcode project on main |
| --- | --- |
| iPhone and iPad | [iOS/DreamCAST-iOS.xcodeproj](iOS/DreamCAST-iOS.xcodeproj) |
| Apple TV | [tvOS/DreamCAST-tvOS.xcodeproj](tvOS/DreamCAST-tvOS.xcodeproj) |

Both projects use the same three local Swift packages. From the repository root, run:

```bash
bash iOS/Scripts/prepare-ios-local-packages.sh
```

Open the project for your device in Xcode. Each app reads its own local configuration from its platform folder.

## License and credits

DreamCAST TV builds on [Lume](https://github.com/bilipp/Lume) and [DreamCAST TV](https://github.com/skidazzit/Dreamcast-TV). See the [AGPL-3.0 license](LICENSE) and the acknowledgements in Settings.
