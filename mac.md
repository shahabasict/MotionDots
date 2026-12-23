# mac.md - superseded

This file used to hold instructions for an AI agent running on a Mac. There is no agent on the Mac, so the testing is now a script:

**See `devtest/README.md`** and run `bash devtest/run.sh`.

The script does what the agent was going to do: set up the tools without admin rights, check the phone, build/test/install, record the guided sessions A (stationary), B (hand tilt, gyro sign check) and optionally C (desk pushes) and D (real vehicle), pull and analyse the recordings, and write `REPORT.md` plus a zip to bring back. Rationale: `DECISIONS.md` (2026-12-22 entry).
