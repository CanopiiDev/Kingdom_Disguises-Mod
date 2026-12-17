#!/usr/bin/env python3
"""Merge several Minecraft resource packs into one, the way the game layers them.

Usage:
    python3 merge_packs.py -o merged.zip lowest.zip middle.zip highest.zip

Packs are given from LOWEST to HIGHEST priority, the same order as the bottom-to-top order in
Minecraft's resource pack screen: when two packs contain the same file, the later one wins.

Some files are not replaced but combined, as Minecraft itself does when packs are stacked:

* ``assets/<ns>/sounds.json``: events are merged; a higher pack's sounds are added to the event
  unless that pack sets ``"replace": true``.
* ``assets/<ns>/atlases/*.json``: the ``sources`` lists are concatenated (lowest pack first).
* ``assets/<ns>/lang/*.json``: keys are merged; the higher pack wins per key.
* ``assets/<ns>/font/*.json``: the ``providers`` lists are concatenated (lowest pack first).
* ``pack.mcmeta``: a new one is written. ``pack_format`` is the highest found (a warning is printed
  if the packs differ), and overlay entries of every pack are kept.

Afterwards every model, texture and sound reference is checked and anything missing is reported.
Only the Python standard library is used. Input packs can be ``.zip`` files or extracted folders.
"""
from __future__ import annotations

import argparse
import fnmatch
import hashlib
import io
import json
import os
import re
import sys
import zipfile
from pathlib import PurePosixPath

MERGED_JSON = ("sounds", "atlas", "lang", "font")
# Vanilla folders that a pack may reference without shipping them.
VANILLA_PREFIXES = ("block/", "item/", "entity/", "builtin/")


# --------------------------------------------------------------------------- reading packs

class Pack:
    """Read-only view of a pack: a zip file or a folder."""

    def __init__(self, path: str):
        self.path = path
        self.name = os.path.basename(path.rstrip("/\\"))
        self.files: dict[str, object] = {}
        if os.path.isdir(path):
            root = self._find_root_dir(path)
            for dirpath, _, names in os.walk(root):
                for n in names:
                    full = os.path.join(dirpath, n)
                    rel = os.path.relpath(full, root).replace(os.sep, "/")
                    self.files[rel] = full
            self._zip = None
        else:
            self._zip = zipfile.ZipFile(path)
            names = [n for n in self._zip.namelist() if not n.endswith("/")]
            prefix = self._find_root_prefix(names)
            for n in names:
                if n.startswith(prefix):
                    self.files[n[len(prefix):]] = n
        if "pack.mcmeta" not in self.files:
            raise SystemExit(f"{path}: no pack.mcmeta found, is this a resource pack?")

    @staticmethod
    def _find_root_dir(path: str) -> str:
        # Accept a folder that holds the pack one level deeper (as some extractors produce).
        if os.path.isfile(os.path.join(path, "pack.mcmeta")):
            return path
        for dirpath, _, names in os.walk(path):
            if "pack.mcmeta" in names:
                return dirpath
        return path

    @staticmethod
    def _find_root_prefix(names: list[str]) -> str:
        best = None
        for n in names:
            if n == "pack.mcmeta" or n.endswith("/pack.mcmeta"):
                prefix = n[: -len("pack.mcmeta")]
                if best is None or len(prefix) < len(best):
                    best = prefix
        return best or ""

    def read(self, rel: str) -> bytes:
        src = self.files[rel]
        if self._zip is not None:
            return self._zip.read(src)
        with open(src, "rb") as fh:
            return fh.read()

    def json(self, rel: str):
        return json.loads(self.read(rel).decode("utf-8-sig"))


def kind_of(rel: str) -> str | None:
    """Which merge rule applies to a path (also inside overlay folders)."""
    parts = PurePosixPath(rel).parts
    try:
        i = parts.index("assets")
    except ValueError:
        return None
    rest = parts[i + 1:]
    if len(rest) == 2 and rest[1] == "sounds.json":
        return "sounds"
    if len(rest) == 3 and rest[2].endswith(".json"):
        return {"atlases": "atlas", "lang": "lang", "font": "font"}.get(rest[1])
    return None


# --------------------------------------------------------------------------- merging

def merge_sounds(docs):
    out: dict = {}
    for d in docs:
        for event, value in d.items():
            if event not in out or value.get("replace"):
                out[event] = json.loads(json.dumps(value))
                continue
            cur = out[event]
            seen = {json.dumps(s, sort_keys=True) for s in cur.get("sounds", [])}
            for s in value.get("sounds", []):
                if json.dumps(s, sort_keys=True) not in seen:
                    cur.setdefault("sounds", []).append(s)
            for k, v in value.items():
                if k not in ("sounds", "replace"):
                    cur[k] = v
    return out


def merge_list_key(docs, key):
    out: list = []
    seen = set()
    for d in docs:
        for entry in d.get(key, []):
            k = json.dumps(entry, sort_keys=True)
            if k not in seen:
                seen.add(k)
                out.append(entry)
    return {key: out}


def merge_lang(docs):
    out: dict = {}
    for d in docs:
        out.update(d)
    return out


def merge(packs: list[Pack], drop: list[str], description: str | None):
    files: dict[str, bytes] = {}
    owner: dict[str, str] = {}
    special: dict[str, list] = {}
    overridden: list[tuple[str, str, str]] = []
    formats = []
    overlays: list[dict] = []

    for pack in packs:
        meta = pack.json("pack.mcmeta")
        formats.append((pack.name, meta.get("pack", {}).get("pack_format")))
        for entry in meta.get("overlays", {}).get("entries", []):
            if entry not in overlays:
                overlays.append(entry)
        for rel in sorted(pack.files):
            if rel in ("pack.mcmeta", "pack.png") or any(fnmatch.fnmatch(rel, p) for p in drop):
                continue
            kind = kind_of(rel)
            if kind in MERGED_JSON:
                try:
                    special.setdefault(rel, []).append((kind, pack.json(rel)))
                    continue
                except ValueError as exc:
                    print(f"warning: {pack.name}: {rel} is not valid JSON ({exc}), copying as is")
            data = pack.read(rel)
            if rel in files and files[rel] != data:
                overridden.append((rel, owner[rel], pack.name))
            files[rel] = data
            owner[rel] = pack.name

    for rel, entries in special.items():
        kind = entries[0][0]
        docs = [d for _, d in entries]
        if kind == "sounds":
            merged = merge_sounds(docs)
        elif kind == "atlas":
            merged = merge_list_key(docs, "sources")
        elif kind == "font":
            merged = merge_list_key(docs, "providers")
        else:
            merged = merge_lang(docs)
        files[rel] = (json.dumps(merged, indent=2, ensure_ascii=False) + "\n").encode("utf-8")

    known = [f for _, f in formats if isinstance(f, int)]
    if len(set(known)) > 1:
        print("warning: the packs use different pack_format values:")
        for name, f in formats:
            print(f"  {f}\t{name}")
    pack_meta = {"pack": {"pack_format": max(known) if known else 46,
                          "description": description or "Merged: " + ", ".join(p.name for p in packs)}}
    if overlays:
        pack_meta["overlays"] = {"entries": overlays}
    files["pack.mcmeta"] = (json.dumps(pack_meta, indent=2, ensure_ascii=False) + "\n").encode("utf-8")
    for pack in reversed(packs):
        if "pack.png" in pack.files:
            files["pack.png"] = pack.read("pack.png")
            break
    return files, overridden


# --------------------------------------------------------------------------- checking

def split_id(ref: str, default_ns: str = "minecraft"):
    return ref.split(":", 1) if ":" in ref else (default_ns, ref)


def check(files: dict[str, bytes]):
    """Reports references to models, textures and sounds that do not exist in the merged pack."""
    problems = []
    roots = [""] + sorted({rel.split("/assets/")[0] + "/" for rel in files if "/assets/" in rel})

    def exists(ns, folder, path, ext):
        return any(f"{r}assets/{ns}/{folder}/{path}{ext}" in files for r in roots)

    def is_vanilla(ns, path):
        return ns == "minecraft" and path.startswith(VANILLA_PREFIXES)

    for rel, data in files.items():
        if not rel.endswith(".json") or "/assets/" not in "/" + rel:
            continue
        try:
            doc = json.loads(data.decode("utf-8-sig"))
        except ValueError as exc:
            problems.append(f"{rel}: invalid JSON ({exc})")
            continue
        parts = PurePosixPath(rel).parts
        i = parts.index("assets")
        folder = parts[i + 2] if len(parts) > i + 2 else ""
        if folder == "items":
            for m in re.findall(r'"model"\s*:\s*"([^"]+)"', data.decode("utf-8-sig")):
                ns, p = split_id(m)
                if not is_vanilla(ns, p) and not exists(ns, "models", p, ".json"):
                    problems.append(f"{rel}: model '{m}' does not exist")
        elif folder == "models" and isinstance(doc, dict):
            parent = doc.get("parent")
            if isinstance(parent, str):
                ns, p = split_id(parent)
                if not is_vanilla(ns, p) and not exists(ns, "models", p, ".json"):
                    problems.append(f"{rel}: parent '{parent}' does not exist")
            for tex in (doc.get("textures") or {}).values():
                if isinstance(tex, str) and not tex.startswith("#"):
                    ns, p = split_id(tex)
                    if not is_vanilla(ns, p) and not exists(ns, "textures", p, ".png"):
                        problems.append(f"{rel}: texture '{tex}' does not exist")
        elif kind_of(rel) == "sounds" and isinstance(doc, dict):
            for event, value in doc.items():
                for s in value.get("sounds", []):
                    if isinstance(s, dict) and s.get("type") == "event":
                        continue
                    name = s if isinstance(s, str) else s.get("name", "")
                    ns, p = split_id(name)
                    if not exists(ns, "sounds", p, ".ogg"):
                        problems.append(f"{rel}: sound file '{name}' (event '{event}') does not exist")
    return problems


# --------------------------------------------------------------------------- main

def main(argv=None):
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("packs", nargs="+", help="packs (.zip or folder), LOWEST priority first")
    ap.add_argument("-o", "--output", required=True, help="output .zip")
    ap.add_argument("--description", help="description for pack.mcmeta")
    ap.add_argument("--drop", action="append", default=[],
                    help="glob of files to leave out, e.g. --drop '*.bbmodel' (can be repeated)")
    args = ap.parse_args(argv)

    packs = [Pack(p) for p in args.packs]
    files, overridden = merge(packs, args.drop, args.description)

    for rel, low, high in overridden:
        print(f"conflict: {rel}: '{high}' replaces the version from '{low}'")

    buf = io.BytesIO()
    with zipfile.ZipFile(buf, "w", zipfile.ZIP_DEFLATED, compresslevel=9) as z:
        for rel in sorted(files):
            info = zipfile.ZipInfo(rel, date_time=(2020, 1, 1, 0, 0, 0))
            info.compress_type = zipfile.ZIP_DEFLATED
            z.writestr(info, files[rel])
    data = buf.getvalue()
    with open(args.output, "wb") as fh:
        fh.write(data)

    problems = check(files)
    for p in problems:
        print("missing: " + p)
    print(f"\n{len(files)} files, {len(data) / 1_000_000:.1f} MB -> {args.output}")
    print(f"{len(overridden)} conflicts (higher pack won), {len(problems)} missing references")
    print("sha1: " + hashlib.sha1(data).hexdigest())
    return 0


if __name__ == "__main__":
    sys.exit(main())
