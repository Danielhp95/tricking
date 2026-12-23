{
  description = "Tricking index: the shell that builds the Android app, and one that also runs it on an emulator";

  # caracole's nixpkgs, so both apps share one Android SDK in the store.
  inputs.nixpkgs.url = "github:NixOS/nixpkgs/55bfb4d7437bd4e09ab7cba58a43bd68eb310044";

  outputs = { self, nixpkgs }:
    let
      system = "x86_64-linux";
      pkgs = import nixpkgs {
        inherit system;
        # The Android SDK is unfree, under Google's licence, accepted here.
        config = { allowUnfree = true; android_sdk.accept_license = true; };
      };

      # What app/build.gradle.kts builds with: they change together.
      platformVersion = "36";
      buildToolsVersion = "36.0.0";

      sdkFor = emulator: (pkgs.androidenv.composeAndroidPackages ({
        platformVersions = [ platformVersion ];
        buildToolsVersions = [ buildToolsVersion ];
        includeNDK = false;
        includeCmake = false;
        includeSources = false;
        includeEmulator = emulator;
        includeSystemImages = emulator;
      } // pkgs.lib.optionalAttrs emulator {
        emulatorVersion = "37.2.4";
        systemImageTypes = [ "google_apis" ];
        abiVersions = [ "x86_64" ];
      })).androidsdk;

      jdk = pkgs.jdk17_headless;
      gradle = pkgs.gradle_8.override { java = jdk; };

      shellFor = emulator:
        let
          sdk = sdkFor emulator;
          home = "${sdk}/libexec/android-sdk";
        in pkgs.mkShell {
          # Python and ffmpeg are for tools/, the rest for the app.
          packages = [ jdk gradle sdk pkgs.python3 pkgs.ffmpeg-headless ];
          JAVA_HOME = jdk.home;
          ANDROID_HOME = home;
          ANDROID_SDK_ROOT = home;
          # The Android Gradle plugin fetches aapt2 from Maven, a binary NixOS can't run: build-tools' copy instead.
          GRADLE_OPTS = "-Dorg.gradle.project.android.aapt2FromMavenOverride=${home}/build-tools/${buildToolsVersion}/aapt2";
          shellHook = pkgs.lib.optionalString emulator ''
            export PATH="${home}/emulator:${home}/platform-tools:$PATH"
          '';
        };
    in {
      devShells.${system} = {
        default = shellFor false;
        emulator = shellFor true;
      };
    };
}
