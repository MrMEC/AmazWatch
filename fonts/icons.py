"""Builds core/src/main/resources/icons.txt, the shapes of the icons that watch faces put beside a value.

    pip install pillow numpy cairosvg
    npm pack @mdi/svg bootstrap-icons @material-symbols/svg-400   # unpack each into a folder: mdi, bootstrap, material
    python3 fonts/icons.py <folder>

Material Design Icons and Material Symbols are Apache 2.0, Bootstrap Icons is MIT. Only coarse shapes are kept.
One icon a line: what it stands for, width / height * 100, and its ink in a tight grid of 16 x 16, a hex digit a cell.
"""
import io, os, re, sys
import cairosvg
import numpy as np
from PIL import Image

HERE = os.path.dirname(os.path.abspath(__file__))
SETS = {
    "WATCH": ["m/watch", "m/watch-variant", "b/smartwatch", "b/watch", "s/watch", "s/watch-fill", "s/watch_screentime", "s/watch_wake"],
    "PHONE": ["m/cellphone", "m/cellphone-text", "m/cellphone-basic", "b/phone", "b/phone-fill", "s/mobile", "s/mobile-fill", "s/mobile_2", "s/mobile_2-fill", "s/mobile_3", "s/mobile_3-fill", "b/tablet", "m/tablet"],
    "BATTERY": ["m/battery", "m/battery-20", "m/battery-50", "m/battery-80", "m/battery-outline", "m/battery-charging", "m/battery-charging-outline", "m/lightning-bolt", "m/lightning-bolt-outline", "m/flash", "m/flash-outline",
                "b/battery", "b/battery-full", "b/battery-half", "b/battery-low", "b/battery-charging", "b/lightning", "b/lightning-fill", "b/lightning-charge", "b/lightning-charge-fill",
                "s/battery_full", "s/battery_0_bar", "s/battery_3_bar", "s/battery_5_bar", "s/battery_horiz_050", "s/battery_horiz_075", "s/battery_android_4", "s/battery_android_full", "s/bolt", "s/bolt-fill"],
    "HEART": ["m/heart", "m/heart-outline", "m/heart-pulse", "m/pulse", "b/heart", "b/heart-fill", "b/heart-pulse", "b/heart-pulse-fill", "b/suit-heart", "b/suit-heart-fill", "b/activity", "s/favorite", "s/favorite-fill", "s/ecg_heart", "s/ecg_heart-fill", "s/cardiology", "s/ecg"],
    "STEPS": ["m/walk", "m/run", "m/run-fast", "m/shoe-print", "m/foot-print", "m/shoe-sneaker", "b/person-walking", "s/directions_walk", "s/directions_run", "s/footprint", "s/footprint-fill", "s/steps", "s/steps-fill"],
    "FLAME": ["m/fire", "b/fire", "s/local_fire_department", "s/local_fire_department-fill", "s/mode_heat", "s/mode_heat-fill", "o/flame-drop"],
    "CALENDAR": ["m/calendar", "m/calendar-blank", "m/calendar-blank-outline", "m/calendar-month", "m/calendar-month-outline", "m/calendar-today", "m/calendar-week", "b/calendar", "b/calendar-fill", "b/calendar-date", "b/calendar-date-fill",
                 "b/calendar-event", "b/calendar-event-fill", "b/calendar-week", "b/calendar3", "b/calendar3-fill", "b/calendar4", "s/calendar_today", "s/calendar_today-fill", "s/calendar_month", "s/calendar_month-fill"],
    "WEATHER": ["m/thermometer", "m/thermometer-high", "m/weather-cloudy", "m/weather-partly-cloudy", "m/weather-rainy", "m/weather-sunny", "m/weather-lightning", "m/weather-snowy", "m/weather-night", "b/thermometer", "b/thermometer-half", "b/cloud", "b/cloud-fill",
                "b/cloud-sun", "b/cloud-sun-fill", "b/cloud-rain", "b/cloud-rain-fill", "b/sun", "b/sun-fill", "b/cloud-lightning", "b/cloud-snow", "s/thermostat", "s/sunny", "s/sunny-fill", "s/cloud", "s/partly_cloudy_day", "s/partly_cloudy_day-fill"],
    "PLACE": ["m/map-marker", "m/map-marker-outline", "m/map-marker-distance", "m/road-variant", "b/geo-alt", "b/geo-alt-fill", "s/location_on", "s/location_on-fill", "s/distance"],
    # Values that the watch has no number for, or marks that say nothing about one.
    "OTHER": ["b/bell", "b/bell-fill", "m/bell", "m/bell-outline", "b/chat", "b/chat-fill", "m/message", "m/message-text", "b/envelope", "b/envelope-fill", "b/alarm", "b/alarm-fill", "m/alarm", "b/stopwatch", "m/timer-outline", "m/timer-sand",
              "m/bluetooth", "b/bluetooth", "m/water", "m/water-outline", "b/droplet", "b/droplet-fill", "m/umbrella", "b/umbrella", "b/moon", "b/moon-fill", "m/bed", "m/sleep", "b/clock", "b/clock-fill", "m/weather-windy", "b/wind",
              "m/weather-sunset-up", "m/weather-sunset-down", "b/sunrise", "b/sunset", "m/stairs", "m/star", "b/star", "m/cog", "b/gear", "m/wifi", "m/percent", "m/music", "b/telephone", "b/telephone-fill", "m/emoticon-outline", "b/lungs", "m/brain", "m/arrow-up", "m/arrow-down", "m/trophy", "m/target"],
}
# "o" is for drawings of our own, of styles that none of the sets have.
FOLDERS = {"o": os.path.join(HERE, "icons"), "m": "mdi/svg", "b": "bootstrap/icons", "s": "material/rounded"}


def shape(path):
    svg = re.sub(r"<style.*?</style>", "", open(path).read()).replace("currentColor", "#000")
    svg = re.sub(r'\s(width|height)="[^"]*"', "", svg, count=2)
    ink = np.asarray(Image.open(io.BytesIO(cairosvg.svg2png(svg.encode(), output_width=320, output_height=320))).convert("RGBA"))[..., 3]
    rows, columns = np.where(ink.max(1) > 127)[0], np.where(ink.max(0) > 127)[0]
    ink = ink[rows[0]:rows[-1] + 1, columns[0]:columns[-1] + 1]
    cells = (np.asarray(Image.fromarray(ink).resize((16, 16), Image.BOX)).astype(int) * 15 + 127) // 255
    return f"{round(ink.shape[1] / ink.shape[0] * 100)} " + "".join("%x" % c for c in cells.flatten())


if __name__ == "__main__":
    lines = [f"{kind} {shape(os.path.join(sys.argv[1], FOLDERS[name[0]], name[2:] + '.svg'))}" for kind, names in SETS.items() for name in names]
    out = os.path.join(HERE, "../core/src/main/resources/icons.txt")
    os.makedirs(os.path.dirname(out), exist_ok=True)
    open(out, "w").write("\n".join(lines) + "\n")
    print(len(lines), "icons,", os.path.getsize(out), "bytes")
