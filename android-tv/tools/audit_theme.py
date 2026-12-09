#!/usr/bin/env python3
"""Detect desktop/TV visual token drift without copying binary assets into source."""
from pathlib import Path
import xml.etree.ElementTree as ET
root = Path(__file__).resolve().parents[2]
desktop = root / "src/ScrcpyDex.App/Styles"
tv = root / "android-tv/app/src/main/res"
x = "{http://schemas.microsoft.com/winfx/2006/xaml}Key"
android = "{http://schemas.android.com/apk/res/android}"
colors = {node.get(x): node.text.strip().upper() for node in ET.parse(desktop/"ThemeColors.axaml").getroot() if node.tag.endswith("}Color")}
android_colors = {node.get("name"): node.text.strip().upper() for node in ET.parse(tv/"values/tv_colors.xml").getroot()}
mapping = {
    "canvas":"CanvasSolid","well":"WellBackground","card":"CardBackground","elevated":"CardElevated",
    "control":"ControlBackground","selected":"ControlSelected","border":"OuterBorder",
    "primary":"LabelPrimary","secondary":"LabelBright","accent":"AccentOrange","accent_border":"AccentOrangeBorder","danger":"DangerRed",
}
for android_key, desktop_key in mapping.items():
    assert android_colors["tv_"+android_key] == colors["Color_Theme"+desktop_key], android_key
icons = {node.get(x): node.text.strip() for node in ET.parse(desktop/"ThemeIcons.axaml").getroot() if node.tag.endswith("}StreamGeometry")}
for file, key in {"refresh":"Refresh","wifi":"Wifi","gear":"Gear","play":"Play","stop":"Stop","terminal":"Terminal"}.items():
    path = ET.parse(tv/("drawable/tv_"+file+".xml")).getroot().find("path")
    assert path is not None and path.get(android+"pathData") == icons["Icon_"+key], file
print(f"Desktop parity: {len(mapping)} colors, 6 icons")
