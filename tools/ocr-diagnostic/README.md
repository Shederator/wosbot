# OCR diagnostic

Compare Frostguard's OCR layouts on a saved image and crop. The tool calls
`OcrEngine`, including its 4x bilinear preprocessing, Tess4J, and the same
English trained data and settings used by the application. It reads images without
changing them. Java 21 and native Tesseract libraries available to Tess4J are
required; Linux typically needs the system Tesseract and Leptonica libraries.

From the repository root, with Java 21 and the Maven wrapper:

```sh
bash tools/ocr-diagnostic/run.sh path/to/screenshot.png 200 1025 690 1100
```

In Windows PowerShell, from the repository root:

```powershell
.\tools\ocr-diagnostic\run.ps1 'C:\path\to\screenshot.png' 200 1025 690 1100
```

Coordinates are left, top, right, bottom; right and bottom are exclusive.
`DEFAULT` uses the no-settings single-line path, while the other
lines use explicit layouts. Output is the text returned by Frostguard, which
removes line breaks. This compares a saved PNG, not a live emulator capture;
pixel format, timing, installed native libraries and platform can differ. Run
on the target machine for platform-specific diagnosis. Captures can contain
private account information; do not commit them, and redact before sharing.
