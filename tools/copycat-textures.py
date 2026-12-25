#!/usr/bin/env python3
"""Makes copycat_textures.txt: what every full block looks like, for copycats in our resource pack (CopycatModels).
Run it again after an update of Minecraft that adds blocks:
    python3 tools/copycat-textures.py ~/.gradle/caches/fabric-loom/26.2/minecraft-client.jar
"""
import json, os, sys, zipfile

SIDES = ["down", "up", "north", "south", "west", "east"]
# the variant that's a block's default state, for blocks whose variants look different
DEFAULTS = {"axis": "y", "facing": "north", "snowy": "false", "lit": "false", "powered": "false", "age": "0", "charges": "0",
            "dusted": "0", "creaking_heart_state": "uprooted", "natural": "false", "honey_level": "0", "extended": "false"}
# blocks that are drawn in several parts, or with their sides twice
BY_HAND = {name: [f"block/{name}"] * 6 for name in ("brown_mushroom_block", "red_mushroom_block", "mushroom_stem")}
BY_HAND["mangrove_roots"] = ["block/mangrove_roots_top"] * 2 + ["block/mangrove_roots_side"] * 4
# the only blocks that the game gives a colour (BlockColors): other models say they have one too, like cherry leaves
TINTED = {"grass_block"} | {tree + "_leaves" for tree in ("oak", "spruce", "birch", "jungle", "acacia", "dark_oak", "mangrove")}
jar = zipfile.ZipFile(os.path.expanduser(sys.argv[1]))


def plain(name):
    return name.removeprefix("minecraft:")


def read(path):
    return json.loads(jar.read("assets/minecraft/" + path + ".json"))


def model(name):
    """The elements of a model and what its textures are."""
    textures, elements = {}, None
    while name:
        data = read("models/" + plain(name))
        for key, value in data.get("textures", {}).items():
            textures.setdefault(key, value["sprite"] if isinstance(value, dict) else value)
        elements = elements or data.get("elements")
        name = data.get("parent")

    def texture(ref):
        while ref.startswith("#"):
            ref = textures[ref[1:]]
        return plain(ref)

    return elements or [], texture


def default(variants):
    for key, value in variants.items():
        props = dict(p.split("=") for p in key.split(",") if p)
        if all(DEFAULTS.get(k) == v for k, v in props.items()):
            return value[0] if isinstance(value, list) else value
    return None


def looks(block):
    """The texture of each side: "*" in front is tinted with the biome's colour, "+" is another one over it."""
    variants = read("blockstates/" + block).get("variants")
    look = variants and default(variants)
    if not look or look.get("x") or look.get("y"):
        return None
    elements, texture = model(look["model"])
    sides = {}
    for e in elements:
        if e["from"] != [0, 0, 0] or e["to"] != [16, 16, 16]:
            continue
        for side, face in e["faces"].items():
            if face.get("uv", [0, 0, 16, 16]) != [0, 0, 16, 16] or face.get("rotation"):
                return None
            sides.setdefault(side, []).append(("*" if "tintindex" in face and block in TINTED else "") + texture(face["texture"]))
    return ["+".join(sides[s]) for s in SIDES] if len(sides) == 6 else None


lines = []
for path in sorted(jar.namelist()):
    if path.startswith("assets/minecraft/blockstates/") and path.endswith(".json"):
        name = os.path.basename(path)[:-5]
        found = BY_HAND.get(name) or looks(name)
        if found:
            lines.append(" ".join([name] + (found[:1] if len(set(found)) == 1 else found)))
out = os.path.join(os.path.dirname(__file__), "..", "src", "main", "resources", "data", "solsmod", "copycat_textures.txt")
with open(out, "w") as f:
    f.write("# made by tools/copycat-textures.py: a block and its texture, or those of its down, up, north, south, west and east side\n")
    f.write("\n".join(lines) + "\n")
print(len(lines), "blocks")
