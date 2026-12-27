# SmartwatchCalendarFilter app: Development Guidelines

## Project Context

- **Purpose**: The purpose of this application is to make it easy to see a shortlist of upcoming events on a smartwatch even while the paired mobile phone displays additional calendars. It's also important for a watch face complication to show the next upcoming event from the shortlist.
- **Priorities**: Usability including well-designed visualizations and UI controls, reliability, development maintainability for improving the app and updating it for new Android releases, and test coverage.
- **A hobby project**: This is a hobby project, open source and free of charge. It gets intermittent attention. The code must be written for readability and testability. It needs more test coverage.
- **A free app**: This is a hobby project. It might get published on the Google Play store, but that will require more time invested in testing, debugging, and OS workarounds across mobile and wear OS versions and hardware variations.

## Tooling & Environment

- **Tech stack**: The mobile and wear apps are written in Kotlin with Jetpack Compose.
- **OS API Versions**: Initially, `minSdk = 26` for mobile and `minSdk = 30` for wear. However, it's fine to increase these `minSdk` versions if that's useful to avoid old OS bugs or to use new OS features without significant compatibility code. If the opportunity arises, ask.
- **Testing**: Maintain and grow the test coverage. Attend to Android Studio Inspection warnings.
- **Tools**: Android Studio, Antigravity, and Antigravity IDE. fish and bash shells on macOS.
