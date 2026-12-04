# 10. Window tests run on JavaFX's headless platform, not on Xvfb

## Context

Most of Torrenta's behaviour lives in its window, and UI bugs are visual and do not throw. Tests
that need a display need Xvfb on Linux CI and something else on macOS and Windows, and a GPU
driver can crash a test JVM (an NVIDIA desktop did).

## Decision

`@FxTest` starts the toolkit on JavaFX's own headless platform (`glass.platform=Headless`,
`prism.order=sw`, set by surefire before any test class loads), and `WindowFixture` opens the real
`MainWindow` on a `FakeEngine`. The capture hook's actions are the tests' vocabulary, and
`ScreenshotsFxTest` renders the README's screenshots from the same fixture.

## Consequences

- Every window test runs the same on the three CI systems, with no display server.
- Focus between windows does not move on the headless platform, so a test cannot rely on it.
- What only a real display shows (a native file chooser, the platform's window frame) is left to
  the capture hook and a person.
