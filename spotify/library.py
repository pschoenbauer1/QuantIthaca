"""List the current user's Spotify playlists and saved albums, or show the contents of one."""

from __future__ import annotations

import argparse
import os

import spotipy
from spotipy.oauth2 import SpotifyOAuth

SCOPE = (
    "user-library-read playlist-read-private playlist-read-collaborative "
    "user-modify-playback-state user-read-playback-state"
)
REDIRECT_URI = "http://127.0.0.1:8888/callback"


def _client() -> spotipy.Spotify:
    auth_manager = SpotifyOAuth(
        client_id=os.environ["SPOTIFY_CLIENT_ID"],
        client_secret=os.environ["SPOTIFY_CLIENT_SECRET"],
        redirect_uri=REDIRECT_URI,
        scope=SCOPE,
    )
    return spotipy.Spotify(auth_manager=auth_manager)


def _track_label(track: dict) -> str:
    artists = ", ".join(artist["name"] for artist in track["artists"])
    return f"{artists} - {track['name']}"


def get_playlist_names(sp: spotipy.Spotify | None = None) -> list[str]:
    """Return the name of every playlist the user has."""
    sp = sp or _client()
    names: list[str] = []

    playlists = sp.current_user_playlists(limit=50)
    while playlists:
        names.extend(playlist["name"] for playlist in playlists["items"])
        playlists = sp.next(playlists) if playlists["next"] else None

    return names


def get_saved_album_names(sp: spotipy.Spotify | None = None) -> list[str]:
    """Return the name of every album the user has saved."""
    sp = sp or _client()
    names: list[str] = []

    albums = sp.current_user_saved_albums(limit=50)
    while albums:
        names.extend(item["album"]["name"] for item in albums["items"])
        albums = sp.next(albums) if albums["next"] else None

    return names


def _find_playlist_id(sp: spotipy.Spotify, name: str) -> str | None:
    playlists = sp.current_user_playlists(limit=50)
    while playlists:
        for playlist in playlists["items"]:
            if playlist["name"] == name:
                return playlist["id"]
        playlists = sp.next(playlists) if playlists["next"] else None
    return None


def _find_album_id(sp: spotipy.Spotify, name: str) -> str | None:
    albums = sp.current_user_saved_albums(limit=50)
    while albums:
        for item in albums["items"]:
            if item["album"]["name"] == name:
                return item["album"]["id"]
        albums = sp.next(albums) if albums["next"] else None
    return None


def get_playlist_tracks(sp: spotipy.Spotify, playlist_id: str) -> list[str]:
    """Return 'Artist - Title' for every track in the given playlist."""
    tracks: list[str] = []
    items = sp.playlist_items(playlist_id, limit=100)
    while items:
        for item in items["items"]:
            track = item.get("track")
            if track and track.get("artists"):
                tracks.append(_track_label(track))
        items = sp.next(items) if items["next"] else None
    return tracks


def get_album_tracks(sp: spotipy.Spotify, album_id: str) -> list[str]:
    """Return 'Artist - Title' for every track on the given album."""
    tracks: list[str] = []
    album_tracks = sp.album_tracks(album_id, limit=50)
    while album_tracks:
        for track in album_tracks["items"]:
            tracks.append(_track_label(track))
        album_tracks = sp.next(album_tracks) if album_tracks["next"] else None
    return tracks


def _active_device_id(sp: spotipy.Spotify) -> str | None:
    """Return the currently active device, or any available device as a fallback."""
    devices = sp.devices()["devices"]
    for device in devices:
        if device["is_active"]:
            return device["id"]
    return devices[0]["id"] if devices else None


def play_track(sp: spotipy.Spotify, name: str) -> None:
    """Search for a track by name and start playing it on the active device."""
    results = sp.search(q=name, type="track", limit=1)
    items = results["tracks"]["items"]
    if not items:
        raise SystemExit(f"No track found matching {name!r}")
    sp.start_playback(device_id=_active_device_id(sp), uris=[items[0]["uri"]])


def play_album(sp: spotipy.Spotify, name: str) -> None:
    """Start playing the saved album with this exact name."""
    album_id = _find_album_id(sp, name)
    if album_id is None:
        raise SystemExit(f"No saved album named {name!r} found")
    sp.start_playback(device_id=_active_device_id(sp), context_uri=f"spotify:album:{album_id}")


def play_playlist(sp: spotipy.Spotify, name: str) -> None:
    """Start playing the playlist with this exact name."""
    playlist_id = _find_playlist_id(sp, name)
    if playlist_id is None:
        raise SystemExit(f"No playlist named {name!r} found")
    sp.start_playback(device_id=_active_device_id(sp), context_uri=f"spotify:playlist:{playlist_id}")


if __name__ == "__main__":
    from dotenv import load_dotenv

    load_dotenv()

    parser = argparse.ArgumentParser(description=__doc__)
    group = parser.add_mutually_exclusive_group()
    group.add_argument("--playlist", help="Show the tracks of the playlist with this exact name")
    group.add_argument("--album", help="Show the tracks of the saved album with this exact name")
    group.add_argument("--play-track", help="Search for and play this track on the active device")
    group.add_argument("--play-album", help="Play the saved album with this exact name")
    group.add_argument("--play-playlist", help="Play the playlist with this exact name")
    args = parser.parse_args()

    sp = _client()

    if args.playlist:
        playlist_id = _find_playlist_id(sp, args.playlist)
        if playlist_id is None:
            raise SystemExit(f"No playlist named {args.playlist!r} found")
        for song in get_playlist_tracks(sp, playlist_id):
            print(song)
    elif args.album:
        album_id = _find_album_id(sp, args.album)
        if album_id is None:
            raise SystemExit(f"No saved album named {args.album!r} found")
        for song in get_album_tracks(sp, album_id):
            print(song)
    elif args.play_track:
        play_track(sp, args.play_track)
    elif args.play_album:
        play_album(sp, args.play_album)
    elif args.play_playlist:
        play_playlist(sp, args.play_playlist)
    else:
        print("Playlists:")
        for name in get_playlist_names(sp):
            print(name)

        print("\nAlbums:")
        for name in get_saved_album_names(sp):
            print(name)
