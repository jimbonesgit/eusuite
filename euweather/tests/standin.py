#!/usr/bin/env python3
"""A STAND-IN for the services euweather asks (Open-Meteo's forecast, archive and place search), for an emulator
and a debug build only: every answer is MADE UP here, from a seed, and nothing is asked of anyone.

    python3 euweather/tests/standin.py 8791 [asked.log]

It listens on 127.0.0.1 only (the emulator reaches its computer as 10.0.2.2). A debug build of euweather is pointed
at it with
    adb shell am broadcast -n com.eumeter.euweather/.TestWeather --es url http://10.0.2.2:8791
and hands it the whole address it was about to ask as ?u=…; each one is written to asked.log, so the requests the
phone makes can be read to the letter. The towns are invented (no real town, so nothing invented is said of one).
An address it does not know is answered 404, as a service would refuse it.
"""
import datetime as dt
import json
import math
import random
import sys
import urllib.parse
from http.server import BaseHTTPRequestHandler, HTTPServer

TOWNS = [  # name, admin1, admin2, country, latitude, longitude: all invented
    ("Millbrook", "Upper Shire", "North Riding", "Nowhere", 50.11, -5.21),
    ("Millbrook", "The Coast", "", "Elsewhere", 43.52, 7.04),
    ("Millbrook Ferry", "Upper Shire", "South Riding", "Nowhere", 49.87, -5.02),
    ("Millhaven", "Low Fens", "", "Nowhere", 52.40, 0.31),
    ("Lyonesse", "The Drowned Shore", "", "Nowhere", 49.95, -6.35),
    ("Harbour", "On the coast", "", "Nowhere", 50.10, -5.20),
    ("Upper valley", "In the hills", "", "Nowhere", 47.20, 9.10),
    ("Southmere", "Far South", "", "Antipodea", -41.30, 174.80),
]


def places(name):
    want = name.strip().lower()
    hits = [t for t in TOWNS if t[0].lower().startswith(want)]
    if not hits:
        return {"generationtime_ms": 0.1}
    return {"results": [
        {"id": 1000 + TOWNS.index(t), "name": t[0], "latitude": t[4], "longitude": t[5], "elevation": 12.0,
         "country": t[3], "admin1": t[1], **({"admin2": t[2]} if t[2] else {}), "timezone": "UTC"} for t in hits]}


def value(col, when, lat, r, wet):
    """One made-up figure for [col] at [when] (a date or a datetime)."""
    doy = when.timetuple().tm_yday
    south = -1 if lat < 0 else 1
    season = south * math.cos((doy - 200) / 365.0 * 2 * math.pi)
    hour = getattr(when, "hour", 14)
    day = math.sin(math.pi * max(0, min(12, hour - 6)) / 12.0)
    if col in ("sunrise", "sunset"):
        return when.strftime("%Y-%m-%dT") + ("07:40" if col == "sunrise" else "16:50")
    if col == "weather_code":
        return 61 if wet else 2
    if col == "is_day":
        return 1 if 8 <= hour < 17 else 0
    if col == "temperature_2m_max":
        return round(13 + 7 * season + r.uniform(-3, 3) - (1.5 if wet else 0), 1)
    if col == "temperature_2m_min":
        return round(6.5 + 5.5 * season + r.uniform(-3, 3), 1)
    if col in ("temperature_2m_mean",):
        return round(10 + 6 * season + r.uniform(-2, 2), 1)
    if col in ("temperature_2m", "apparent_temperature", "dew_point_2m"):
        return round(8 + 6 * season + 4 * day + r.uniform(-1, 1) - (4 if col == "dew_point_2m" else 0), 1)
    if col == "precipitation_sum":
        return round(-6.0 * math.log(1 - r.random() * 0.98), 1) if wet else 0.0
    if col in ("precipitation", "rain", "showers"):
        return round(r.uniform(0.2, 2.5), 1) if wet and r.random() < 0.3 else 0.0
    if col == "snowfall_sum":
        return round(r.uniform(0.3, 6), 1) if wet and season < -0.6 and r.random() < 0.4 else 0.0
    if col == "snowfall":
        return round(r.uniform(0.1, 0.8), 1) if wet and season < -0.6 and r.random() < 0.1 else 0.0
    if col == "precipitation_hours":
        return float(r.randint(2, 9)) if wet else 0.0
    if col in ("precipitation_probability", "precipitation_probability_max"):
        return r.randint(55, 95) if wet else r.randint(0, 25)
    if col == "sunshine_duration":
        return round(3600 * max(0.0, (2.2 if wet else 7.5) + 3.5 * season + r.uniform(0, 2)), 0)
    if col in ("wind_speed_10m_max", "wind_speed_10m"):
        return round(16 - 4 * season + r.uniform(0, 14) + (6 if wet else 0), 1)
    if col in ("wind_gusts_10m_max", "wind_gusts_10m"):
        return round(34 - 6 * season + r.uniform(0, 22) + (10 if wet else 0), 1)
    if col == "wind_direction_10m":
        return r.randint(0, 359)
    if col == "relative_humidity_2m":
        return int(82 - 18 * day + r.uniform(0, 6))
    if col == "cloud_cover":
        return int(max(0, min(100, (85 if wet else 40) + r.uniform(-25, 15))))
    if col in ("pressure_msl", "surface_pressure"):
        return round(1013 + r.uniform(-12, 12), 1)
    if col == "uv_index":
        return round(max(0.0, 3 * day * (1 + season)), 1)
    if col == "visibility":
        return 24000.0
    return None  # a column the stand-in does not know: nulls, as a service that has none


def series(q, today):
    lat = float(q.get("latitude", ["50"])[0])
    lon = float(q.get("longitude", ["0"])[0])
    if "start_date" in q:
        first = dt.date.fromisoformat(q["start_date"][0])
        last = dt.date.fromisoformat(q["end_date"][0])
    else:
        first = today - dt.timedelta(days=int(q.get("past_days", ["0"])[0]))
        last = today + dt.timedelta(days=int(q.get("forecast_days", ["7"])[0]) - 1)
    days = [first + dt.timedelta(days=i) for i in range((last - first).days + 1)]
    out = {"latitude": round(lat, 2), "longitude": round(lon, 2), "generationtime_ms": 0.1, "utc_offset_seconds": 0,
           "timezone": "GMT", "timezone_abbreviation": "GMT", "elevation": 12.0}
    # whether a day is wet is the day's own, whatever is asked of it: the same place and day always answer alike
    south = -1 if lat < 0 else 1

    def wet(d):
        r = random.Random(hash((round(lat, 2), round(lon, 2), d.toordinal())) & 0xFFFFFFF)
        return r.random() < 0.42 - 0.16 * south * math.cos((d.timetuple().tm_yday - 200) / 365.0 * 2 * math.pi)

    if "daily" in q:
        cols = q["daily"][0].split(",")
        d_out = {"time": [d.isoformat() for d in days]}
        for c in cols:
            d_out[c] = [value(c, d, lat, random.Random(hash((c, round(lat, 2), d.toordinal())) & 0xFFFFFFF), wet(d)) for d in days]
        out["daily"] = d_out
    if "hourly" in q:
        cols = q["hourly"][0].split(",")
        stamps = [dt.datetime(d.year, d.month, d.day, h) for d in days for h in range(24)]
        h_out = {"time": [s.strftime("%Y-%m-%dT%H:00") for s in stamps]}
        for c in cols:
            r = random.Random(hash((c, round(lat, 2), first.toordinal())) & 0xFFFFFFF)
            h_out[c] = [value(c, s, lat, r, wet(s.date())) for s in stamps]
        out["hourly"] = h_out
    return out


class Handler(BaseHTTPRequestHandler):
    log = None

    def do_GET(self):
        asked = urllib.parse.parse_qs(urllib.parse.urlparse(self.path).query).get("u", [""])[0]
        u = urllib.parse.urlparse(asked)
        q = urllib.parse.parse_qs(u.query)
        answer = None
        if u.netloc == "geocoding-api.open-meteo.com" and u.path == "/v1/search":
            answer = places(q.get("name", [""])[0])
        elif u.netloc == "api.open-meteo.com" and u.path == "/v1/forecast" and "models" not in q:
            answer = series(q, dt.date.today())
        elif u.netloc == "archive-api.open-meteo.com" and u.path == "/v1/archive":
            answer = series(q, dt.date.today())
        if Handler.log:
            with open(Handler.log, "a") as f:
                f.write(("200 " if answer is not None else "404 ") + asked + "\n")
        body = json.dumps(answer if answer is not None else {"error": True, "reason": "The stand-in has no such answer"}).encode()
        self.send_response(200 if answer is not None else 404)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def log_message(self, *a):
        pass


if __name__ == "__main__":
    Handler.log = sys.argv[2] if len(sys.argv) > 2 else None
    HTTPServer(("127.0.0.1", int(sys.argv[1])), Handler).serve_forever()
