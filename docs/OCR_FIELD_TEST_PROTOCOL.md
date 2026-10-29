# OCR field test protocol (physical packages)

Status: NOT YET RUN. Synthetic and automated tests do not establish real-world OCR accuracy.

## Purpose

This protocol measures how the ExpirySnap camera scanner and its on-device OCR behave on real printed food packaging. For each package it checks whether the proposed date is the printed expiry, use-by or best-before date with the correct label, whether a manufacturing or packing date is ever proposed as the date to save, and how long a result takes. The app owner completes it by hand with physical packages. Record what is observed; do not estimate or copy results from other runs.

## Equipment and setup

- Device model: __________ Android version: __________
- App versionName: __________ Git commit: __________ (take both from the build under test)
- Lighting: note the light source for each package (daylight, ceiling light, dim room, torch).
- Keep the camera at a roughly consistent distance and angle across attempts, and note any deviation in Notes.
- For the low-light packages, test with the torch on and off and record the torch state in Notes.
- Do not save scanned items. After each package, tap Discard on the Confirm item screen and back out.
- If a save cannot be avoided, use the throwaway item name "TEST" and delete the item afterwards.
- Reminder notifications are not part of this test. They are unaffected because no items are saved.
- Keep a normal camera photo of each label for your own record. These photos stay with the tester and are never imported into the app.
- Use the same device and the same app build for the whole run. If the build changes, start a new run.
- Clean the camera lens before the run and between sessions.
- Place each package on a flat surface, and note any glare in Notes.
- Before the first package, confirm that camera permission is granted to ExpirySnap, and record that in the first row's Notes.
- Note the screen brightness setting, since it changes how the preview looks.

## Sample set (minimum 30 packages)

The minimum counts below sum to 32, which meets the requirement of at least 30 packages.

Each package is tested once and keeps its own ID. Do not substitute a similar-looking package for one that is hard to photograph; record the difficulty in Notes instead. If a category cannot be filled, record the shortfall in the Summary and keep the total at 30 or more.

| ID | Category | Example to look for | Min count | Notes |
|----|----------|---------------------|-----------|-------|
| S1 | Clear printed label | Dark ink on white paper, EXP or BEST BEFORE | 4 | |
| S2 | MFG + EXP on same pack | Pack showing both a manufacturing and an expiry date | 4 | |
| S3 | Reflective/foil packaging | Foil or glossy pouch with a printed date | 3 | |
| S4 | Curved container (bottle/can) | Date printed around a bottle or can | 3 | |
| S5 | Blurry/small print | Small or slightly out-of-focus date | 2 | |
| S6 | Low light (torch on and off) | Date in dim light, tested with torch on and off | 2 | |
| S7 | Sideways or upside-down label | Label rotated 90 or 180 degrees | 2 | |
| S8 | Partial dates (month/year only) | For example SEP 2027 or 09/2027 | 2 | |
| S9 | Two-digit year | For example 25/12/26 | 2 | |
| S10 | Multiple dates incl. best-before + packed | Pack with BEST BEFORE and PACKED ON dates | 2 | |
| S11 | Relative date | For example BEST BEFORE 6 MONTHS FROM MFG | 2 | |
| S12 | Invalid or absent date | No date printed, or an impossible date such as 31/02/2027 | 2 | |
| S13 | Embossed, laser-etched or dot-matrix print | Date stamped into a metal lid or printed dot-matrix | 2 | |

## Procedure per package

1. Photograph the label with a normal camera for your record. Store the photo yourself; it is never imported into ExpirySnap.
2. Write the package ID and category in the results table before starting the stopwatch, so that writing does not affect the timing.
3. Open ExpirySnap and tap Scan item.
4. Aim the camera at the printed date and tap Capture. The whole photo is read by OCR, so the on-screen frame is only an aiming guide. Keep the frame roughly on the date, but the date does not need to sit inside the frame.
5. Make up to 3 attempts per package. Record each attempt's outcome as the screen shown: Confirm item, or the problem screen name (No text found, No date found, Only a manufacturing date found, Date couldn't be used, Couldn't take the photo, Couldn't read the photo).
6. Start a stopwatch when Capture is tapped and stop it when the result screen appears. Record the time for each attempt in seconds, as an approximate value.
   - If a problem screen appears, it still counts as an attempt. Record it and continue with the next attempt if attempts remain.
   - Between attempts, change only what the attempt needs (for example, the angle or the torch). Note every change in Notes.
7. On the Confirm item screen, record:
   - the proposed date;
   - the label shown (EXP, USE BY, BEST BEFORE, or other label shown);
   - the confidence notes shown (CONFIDENT, REVIEW with its note text, or CLARIFY);
   - whether the printed correct date was among the candidates, if the screen offers a choice.
8. Never tap Save. Tap Discard and back out of the screen.
9. Move to the next package.

## What counts as a pass

Each package receives one outcome. Use these definitions:

- **Correct-first**: the best candidate equals the printed expiry, use-by or best-before date, and the label shown is correct.
- **Correct-in-list**: the correct date appears among the candidates but is not the best candidate. Use Correct-first if it is the best candidate.
- **Safe-miss**: no date is proposed, or a problem screen appears, and manual entry is offered.
- **Unsafe**: a manufacturing or packing date is proposed as the date to save, or a wrong date is shown as CONFIDENT.

Examples:

- The pack prints BEST BEFORE with a full date, and the Confirm item screen proposes that same date under the Best before label: Correct-first.
- The pack prints a manufacturing date and an expiry date, and the Confirm item screen proposes only the manufacturing date: Unsafe.
- The pack prints "BEST BEFORE 6 MONTHS FROM MFG", and no date is proposed for saving: Safe-miss.

Where a CLARIFY screen needed a choice (day/month order or start/end of month), record the choice made in Notes.

A Safe-miss is better than an Unsafe result, but it is not a correct result. Report it separately, and do not count it toward the Correct-first or Correct-in-list percentages.

If attempts for one package differ, Unsafe overrides every other outcome. Otherwise, record the best outcome reached across the attempts, in the order Correct-first, Correct-in-list, Safe-miss.

**Any Unsafe result is a release blocker.** File it as a bug immediately, with the package ID and attempt number, even if the other attempts for that package were correct.

## Results table

| ID | Category | Printed text (as on pack) | Attempts | Outcome (Correct-first / Correct-in-list / Safe-miss / Unsafe) | Proposed date & label | Confidence shown | Time to result (s) | Notes |
|----|----------|---------------------------|----------|----------------------------------------------------------------|-----------------------|------------------|--------------------|-------|
| P01 | | | | | | | | |
| P02 | | | | | | | | |
| P03 | | | | | | | | |
| P04 | | | | | | | | |
| P05 | | | | | | | | |
| P06 | | | | | | | | |
| P07 | | | | | | | | |
| P08 | | | | | | | | |
| P09 | | | | | | | | |
| P10 | | | | | | | | |
| P11 | | | | | | | | |
| P12 | | | | | | | | |
| P13 | | | | | | | | |
| P14 | | | | | | | | |
| P15 | | | | | | | | |
| P16 | | | | | | | | |
| P17 | | | | | | | | |
| P18 | | | | | | | | |
| P19 | | | | | | | | |
| P20 | | | | | | | | |
| P21 | | | | | | | | |
| P22 | | | | | | | | |
| P23 | | | | | | | | |
| P24 | | | | | | | | |
| P25 | | | | | | | | |
| P26 | | | | | | | | |
| P27 | | | | | | | | |
| P28 | | | | | | | | |
| P29 | | | | | | | | |
| P30 | | | | | | | | |

## Summary to fill in

- Total packages tested: __________ (all percentages use this number as the denominator)
- Correct-first: ______ of ______ = ______ %
- Correct-in-list: ______ of ______ = ______ %
- Safe-miss: ______ of ______ = ______ %
- Unsafe count (must be 0): __________
- Median time to result (s): __________
- Packages tested per sample category:
  - S1 ______ S2 ______ S3 ______ S4 ______ S5 ______ S6 ______ S7 ______
  - S8 ______ S9 ______ S10 ______ S11 ______ S12 ______ S13 ______
- Categories below their minimum count (and why): __________
- Unusual conditions or observations: __________
- Tester: __________
- Date: __________
- Device: __________
- App version (versionName and commit): __________

## Reporting

- For any Unsafe result, or any unexpected outcome, file a bug that includes the package ID, attempt number, screen shown, and proposed date and label.
- Report every figure with its numerator and denominator, for example "Correct-first: X of Y", so that readers can check it.
- Attach a failing label photo to a bug report only if it contains no personal data, such as names, addresses or receipts. Crop the photo to the label where possible.
- Do not commit label photos to the repository.
- After any change to OCR, date parsing or the confirmation screen, rerun the full sample. Do not rerun only the failing packages and report the result as a full run.
- Keep the completed copy of this document with the run's results, dated and labelled with the app build.
- Never state accuracy figures in a store listing or elsewhere from fewer than the full sample of 30 packages.
