# CUS — JavaFX referee workspace v0.2

Patch for the previously supplied JavaFX Application Shell v0.1. Java 21, existing JavaFX 21.0.8, no new external library. `cus-client` now depends on `cus-scoring` (same Maven group/version). Server, secretary tables and hardware module are not modified.

## Install on Windows

1. Commit or stash your current changes (`git status`). Extract the ZIP **into the repository root**, merging `cus-client` and `cus-scoring`. The archive contains only new/changed files. If you have edited the five existing client files since v0.1, merge the changes instead of blindly overwriting them. The original root POM and `cus-scoring/pom.xml` are not replaced. The latter must inherit `ru.cus:cus:0.1.0-SNAPSHOT` or the same parent as `cus-client`.
2. Reload Maven projects in IDEA. From the repository root:

```powershell
mvn -pl cus-client -am clean install
mvn -pl cus-client javafx:run
```

The first command is needed to install the new sibling dependency into the local Maven repository. The second runs JavaFX only in `cus-client` (not the aggregator or scoring module).

3. Select **Президент жюри** in the top-right workspace selector. Open a match in **Пульки**, or choose **Свободный бой**. Set names and round times. Turn on **Симуляция**, press **Старт**, click the red/blue numbers of the four judges. One click is one point. The physical-input path is not yet attached. Space controls the timer while the match workspace has focus.
4. **Табло** opens a separate native JavaFX window. If a second display is detected it is placed there and opened fullscreen. Otherwise it opens as a window. F11 toggles fullscreen on the audience window; Esc exits fullscreen. The scoreboard intentionally always uses a dark, high-contrast palette. The operator window still follows the shell theme.

## Behavior

- Four judges, aggregate is the number of judges favoring each corner; ties count for neither. Judge inputs are accepted only in a running round or extra round. Each accepted input adds one point; the same method is used for simulation and later hardware input.
- Round expiry starts a timed break automatically. At break expiry the next round is prepared and awaits manual start. Extra round is available when the last timed stage has ended. Manual early stage transition and time editing are available. No automatic official penalty deduction or winner determination is implemented.
- Click the sanction number to add, small minus to remove. Separate remark/warning counts. Event log is collapsed, last 100 events displayed; no score undo.
- Before changing corners after a fight has started, confirm reset; scores, timer, and penalties are reset instead of silently assigning them to another athlete. Repeat also resets the current session. In the demo bracket a replay of a semifinal invalidates the final, and editing its four participants clears all results after confirmation. A draw cannot advance a tournament bracket; the operator selects an outcome explicitly.
- Navigating away from the match screen pauses the timer; returning resumes the same state only after pressing Start. Starting a different match requires confirmation if the existing one has been used.
- Spectator names and club labels have a fixed-height single-line viewport; overflowing strings scroll continuously instead of wrapping. Total score has independent layout coordinates. The scoreboard shows all four judge scores and penalties.

## Source files

- `cus-scoring/.../FightEngine.java`: pure Java, monotonic timer, score, penalties, immutable snapshots, no JavaFX or server dependencies.
- `cus-client/.../ui/referee/RefereeView.java`: operator screen, free fight, editable demonstration bracket, screen navigation and input bridge `onJudgePress(int judgeNumber, Corner corner)`.
- `cus-client/.../ui/referee/ScoreboardWindow.java`: separate Stage, scrolling single-line titles, four judge tiles.
- `cus-client/.../ui/referee/DemoBracket.java`: local four-person tournament bracket.
- `styles/referee.css`: operator themes and audience palette. Dynamic referee screens are composed in Java; the existing shell remains FXML. This avoids replacing the existing shell or secretary UI with another framework.

## Verification

The pure Java engine and bracket were compiled with OpenJDK 21 and tested via their executable self-tests. XML/FXML parsed successfully. The self-tests are standalone Java main classes, not JUnit tests; Maven Surefire does not automatically execute their assertions. After building, you can invoke them from the repository root:

```powershell
java -cp "cus-scoring/target/classes;cus-scoring/target/test-classes" ru.cus.scoring.FightEngineSelfTest
java -cp "cus-scoring/target/classes;cus-client/target/classes;cus-client/target/test-classes" ru.cus.client.ui.referee.DemoBracketSelfTest
```

No Maven executable, JavaFX libraries, or external network access were available in the creation environment. Full JavaFX compilation and graphical launch (including second-monitor behavior, sizing and CSS) remain to be tested on your computer. The patch is based on the prior v0.1 ZIP, not the current GitHub checkout. No changes were pushed to GitHub. All data are in memory; no SQLite, server synchronization, real tournament generation, official penalty rules, or physical serial protocol yet.
