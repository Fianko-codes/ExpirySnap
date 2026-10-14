
---
name: expiry-date-ocr
description: Use when implementing, testing, or reviewing food-package OCR, expiry date parsing, date-label classification, and ambiguous-date handling in ExpirySnap.
---

# ExpirySnap OCR Skill

## Goal
Accurately propose relevant package dates from
camera images without silently introducing errors.

## Processing pipeline

1. Capture a focused image through CameraX.
2. Perform on-device OCR with ML Kit.
3. Preserve recognized text and layout positions.
4. Extract candidate date expressions.
5. Associate dates with nearby label keywords.
6. Normalize unambiguous dates.
7. Rank candidates by context and confidence.
8. Request explicit user confirmation.
9. Save only confirmed values.

## Recognize labels

EXP, EXPIRY, EXPIRES:
  Expiry candidate.

USE BY:
  Use-by date.

BEST BEFORE, BEST BY, BB:
  Quality date.

MFG, MANUFACTURED, PACKED, PKD:
  Manufacturing or packaging date.
  Never treat as expiry automatically.

## Ambiguity rules

- Do not assume DD/MM or MM/DD without context.
- Do not invent missing day values.
- Handle month-name formats.
- Treat month/year-only dates as partial dates.
- Support user correction.
- Reject impossible dates.
- Never save OCR output without confirmation.

## Required tests

EXP 25/12/2026
USE BY 18 OCT 2026
BEST BEFORE 2027-03-15
MFG 12/08/2026
EXP 03/04/2027
BB SEP 2027
EXP 31/02/2027

Also test:
- Multiple dates on the same package.
- OCR transcription errors.
- Unreadable or partially obscured labels.
- Empty OCR results.
- Dates already in the past.

## Safety and usability

- Do not equate best-before with use-by.
- Avoid presenting OCR as a food-safety guarantee.
- Keep OCR processing on-device.
- Do not retain images unnecessarily.
- Always provide manual entry and correction.

## Completion criteria

Produce deterministic parser tests and run them.
Report failed cases explicitly.
