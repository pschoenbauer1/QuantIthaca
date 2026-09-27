"""Read the latest headlines from The Telegraph's public RSS feed."""

from __future__ import annotations

import xml.etree.ElementTree as ET

import requests

FEED_URL = "https://www.telegraph.co.uk/rss.xml"
HEADERS = {"User-Agent": "Mozilla/5.0 (compatible; QuantIthacaNewsReader/1.0)"}


def get_headlines() -> list[str]:
    """Return the title of every item in The Telegraph's front-page RSS feed."""
    response = requests.get(FEED_URL, headers=HEADERS, timeout=10)
    response.raise_for_status()

    root = ET.fromstring(response.content)
    return [item.findtext("title") for item in root.iter("item")]


if __name__ == "__main__":
    for headline in get_headlines():
        print(headline)
