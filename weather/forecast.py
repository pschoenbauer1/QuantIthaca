"""Fetch a short-term weather forecast for any city, using Open-Meteo (free, no API key)."""

from __future__ import annotations

import argparse

import requests

GEOCODING_URL = "https://geocoding-api.open-meteo.com/v1/search"
FORECAST_URL = "https://api.open-meteo.com/v1/forecast"

# WMO weather interpretation codes: https://open-meteo.com/en/docs
WEATHER_CODES = {
    0: "Clear sky",
    1: "Mainly clear",
    2: "Partly cloudy",
    3: "Overcast",
    45: "Fog",
    48: "Depositing rime fog",
    51: "Light drizzle",
    53: "Moderate drizzle",
    55: "Dense drizzle",
    61: "Slight rain",
    63: "Moderate rain",
    65: "Heavy rain",
    71: "Slight snow",
    73: "Moderate snow",
    75: "Heavy snow",
    80: "Slight rain showers",
    81: "Moderate rain showers",
    82: "Violent rain showers",
    95: "Thunderstorm",
    96: "Thunderstorm with slight hail",
    99: "Thunderstorm with heavy hail",
}


def _geocode(city: str) -> tuple[float, float, str]:
    """Resolve a city name to (latitude, longitude, display name)."""
    response = requests.get(GEOCODING_URL, params={"name": city, "count": 1}, timeout=10)
    response.raise_for_status()
    results = response.json().get("results")
    if not results:
        raise SystemExit(f"No location found matching {city!r}")

    match = results[0]
    display_name = f"{match['name']}, {match.get('country', '')}".strip(", ")
    return match["latitude"], match["longitude"], display_name


def fetch_forecast(city: str, total_days: int = 7) -> dict:
    """Return the raw Open-Meteo response (hourly + daily blocks) plus a display name."""
    latitude, longitude, display_name = _geocode(city)

    response = requests.get(
        FORECAST_URL,
        params={
            "latitude": latitude,
            "longitude": longitude,
            "hourly": "temperature_2m,weathercode,rain,snowfall",
            "daily": "temperature_2m_max,temperature_2m_min,weathercode",
            "forecast_days": total_days,
            "timezone": "auto",
        },
        timeout=10,
    )
    response.raise_for_status()
    data = response.json()
    data["display_name"] = display_name
    return data


def get_forecast(city: str, hourly_days: int = 2, total_days: int = 7) -> list[str]:
    """Return hourly detail for the next few days, then daily summaries for the rest."""
    data = fetch_forecast(city, total_days=total_days)
    display_name = data["display_name"]
    hourly = data["hourly"]
    daily = data["daily"]

    lines = [f"Forecast for {display_name}:"]

    hourly_hours = hourly_days * 24
    for time, temperature, code in zip(
        hourly["time"][:hourly_hours],
        hourly["temperature_2m"][:hourly_hours],
        hourly["weathercode"][:hourly_hours],
    ):
        description = WEATHER_CODES.get(code, "Unknown")
        lines.append(f"{time}: {temperature:.0f}°C, {description}")

    for date, low, high, code in zip(
        daily["time"][hourly_days:],
        daily["temperature_2m_min"][hourly_days:],
        daily["temperature_2m_max"][hourly_days:],
        daily["weathercode"][hourly_days:],
    ):
        description = WEATHER_CODES.get(code, "Unknown")
        lines.append(f"{date}: {low:.0f}-{high:.0f}°C, {description}")

    return lines


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("city", help="City to fetch the forecast for, e.g. 'London'")
    args = parser.parse_args()

    for line in get_forecast(args.city):
        print(line)
