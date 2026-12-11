# Daylight World sidebar evidence

Real 720×1280 World frames captured on a bright snow map, where the tab samples
of a closed sidebar fall on near-white terrain.

- `daylight-expanded-closed.png`: four gathering rows expanded, sidebar closed.
  Before the palette check this frame was classified as an open DAILY tab, so the
  navigator skipped the march-panel collapse and tapped the map.
- `daylight-collapsed-closed.png`: the same map after the caret collapsed the
  panel, sidebar still closed.
- `daylight-daily-open.png`: the sidebar opened over the same map with DAILY
  selected.

The standalone `tools/privacy-redactor/CityLabelRedactor.java` was applied first.
Everything outside the tab strip, march panel and close-handle region
(x 0-500, y 200-600) was then replaced with opaque black. The non-identifying
City button was restored from the source in the two closed frames so the World
anchor remains valid. The images were manually reviewed. No identifying source
frame is part of these resources.
