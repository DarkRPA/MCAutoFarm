#!/usr/bin/env python3
"""Genera src/main/resources/assets/saoautofarm/catalog.json a partir del resource pack de SAOWorld.

El zip del servidor tiene las cabeceras locales corruptas (protección anti-extracción), así que
leemos cada entrada a partir de los offsets del directorio central.

Uso:  python3 -I tools/extract_pack.py <pack.zip> [salida.json]
"""
import json
import re
import struct
import sys
import zipfile
import zlib
from collections import Counter, defaultdict


class Pack:
    def __init__(self, path):
        self.zip = zipfile.ZipFile(path)
        with open(path, "rb") as f:
            self.raw = f.read()
        self.names = set(self.zip.namelist())

    def read(self, name):
        info = self.zip.getinfo(name)
        off = info.header_offset
        n, e = struct.unpack("<HH", self.raw[off + 26:off + 30])
        start = off + 30 + n + e
        data = self.raw[start:start + info.compress_size]
        if info.compress_type == zipfile.ZIP_DEFLATED:
            return zlib.decompressobj(-15).decompress(data)
        return data

    def json(self, name):
        try:
            return json.loads(self.read(name))
        except Exception:
            return None


# ---------------------------------------------------------------- clasificación de modelos
IGNORE_PATTERNS = [
    r"_particle$", r"^vfx_", r"_vfx", r"^skin_", r"^attaque_", r"^tempest_", r"^crazy_cutting",
    r"^slice_n_dice", r"^devour\d", r"^palisade_bite", r"^fracture_", r"^nicholas_vfx", r"_projectile",
    r"^scene_(balai|cook|stockage)$", r"^cadeau", r"^charette", r"^coffre", r"^monture_", r"^mount_",
    r"^pet_", r"^traineau", r"^teleportation$", r"^linkstart$", r"^intro_", r"^player_", r"^dash_effect",
    r"^blocage$", r"^contre_simple$", r"^recul_tactique$", r"^puissance_temporelle$", r"^coloration$",
    r"^internal_fire$", r"^explosive_rush$", r"^sudden_throwing_strike$", r"^skill_", r"_hit$", r"_slash$",
    r"_crack$", r"_whirl$", r"_zone$", r"_griffure$", r"_morsure$", r"_hurlement$", r"_crachat",
    r"^nuage_", r"^monument$", r"^puits", r"^totem_", r"^altar_", r"^mannequin$", r"^livre_",
    r"_os$", r"_tete$", r"_root$", r"_am$", r"^beast_hit", r"^chocobo$", r"^maincoon$", r"^dodo$",
    r"^overlord_destrier$", r"^slime_royale_block$", r"^slime_royal_minion$",
]
NPC_PATTERNS = [r"^scene_townsfolk", r"^akihiko_kayaba$"]
RESOURCE_RULES = [  # (regex, herramienta, categoría)
    (r"^minerais_", "PICKAXE", "ore"),
    (r"^arbre_", "AXE", "wood"),
    (r"^sapin_noel$", "AXE", "wood"),  # abeto de Navidad: recurso de tala, no decorado
    (r"^mielaurier_cristallise$", "PICKAXE", "ore"),
    (r"^(zone_de_peche|zone_peche_.*)$", "FISHING_ROD", "fishing"),
    (r"^(herbe_fraiche|oseille|ortie|trefle|belladone|champignon|racines_manioc|fleur_bleue|jeune_cactus"
     r"|nepenthes|plante_carnivore)$", "SHEARS", "herb"),
]
BOSS = {"boss_illfang", "boss_axe", "asterius", "nicholas", "rootlord", "demon_knight", "minotaure",
        "scorpion_roi", "slime_royal", "gobelin_chef", "sapin_maudit"}  # bonhomme_corrompu no es jefe: va en grupo


def classify(model):
    for pat, tool, cat in RESOURCE_RULES:
        if re.search(pat, model):
            # nepenthes / plante_carnivore son mobs en realidad si tienen partículas de ataque
            if model in ("nepenthes", "plante_carnivore"):
                return {"type": "MOB", "tool": "SWORD", "category": "mob"}
            return {"type": "RESOURCE", "tool": tool, "category": cat}
    for pat in NPC_PATTERNS:
        if re.search(pat, model):
            return {"type": "NPC", "tool": "NONE", "category": "npc"}
    for pat in IGNORE_PATTERNS:
        if re.search(pat, model):
            return {"type": "IGNORE", "tool": "NONE", "category": "ignore"}
    return {"type": "MOB", "tool": "SWORD", "category": "boss" if model in BOSS else "mob"}


_NAMES_ES = None


def names_es():
    """Traducciones al español (src/main/resources/assets/saoautofarm/names_es.json, compartidas con el mod)."""
    global _NAMES_ES
    if _NAMES_ES is None:
        import os
        path = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "src", "main", "resources", "assets", "saoautofarm", "names_es.json")
        with open(path, encoding="utf-8") as f:
            _NAMES_ES = json.load(f)
    return _NAMES_ES


def pretty(model):
    if model in names_es()["models"]:
        return names_es()["models"][model]
    if model.startswith("scene_townsfolk"):
        return "Aldeano"
    return model.replace("_", " ").capitalize()


# ---------------------------------------------------------------- iconos de items
def collect_models(node, out):
    if isinstance(node, dict):
        if node.get("type") == "minecraft:model" and isinstance(node.get("model"), str):
            out.append(node["model"])
        for v in node.values():
            collect_models(v, out)
    elif isinstance(node, list):
        for v in node:
            collect_models(v, out)


def model_texture(pack, model_id):
    ns, path = model_id.split(":", 1) if ":" in model_id else ("minecraft", model_id)
    m = pack.json(f"assets/{ns}/models/{path}.json")
    if not m:
        return None
    tex = (m.get("textures") or {})
    t = tex.get("layer0") or next(iter(tex.values()), None)
    if not t or t.startswith("#"):
        return None
    tns, tpath = t.split(":", 1) if ":" in t else ("minecraft", t)
    full = f"assets/{tns}/textures/{tpath}.png"
    return f"{tns}:textures/{tpath}.png" if full in pack.names else None


def item_icons(pack):
    """item id (ns:path) -> textura gui base (descarta overlays de tier compartidos)."""
    items = {}
    for name in pack.names:
        mm = re.match(r"assets/([^/]+)/items/(.+)\.json$", name)
        if not mm or mm.group(1) in ("modelengine", "minecraft", "saomenu", "saopack", "betterhud"):
            continue
        j = pack.json(name)
        if not j:
            continue
        models = []
        collect_models(j.get("model"), models)
        items[f"{mm.group(1)}:{mm.group(2)}"] = models
    freq = Counter(m for ms in items.values() for m in set(ms))
    icons = {}
    for item, models in items.items():
        for m in sorted(set(models), key=lambda x: freq[x]):
            if freq[m] > 20:
                break
            t = model_texture(pack, m)
            if t:
                icons[item] = t
                break
    return icons


# heurística para asociar modelos -> drop representativo (icono del mapa)
ICON_HINTS = {
    "minerais_": lambda m, d: d.get(m.replace("minerais_", "")),
    "arbre_": lambda m, d: d.get("bois_" + m.replace("arbre_", "")),
}


def find_icon(model, drops):
    for prefix, fn in ICON_HINTS.items():
        if model.startswith(prefix):
            r = fn(model, drops)
            if r:
                return r
    if model in drops:
        return drops[model]
    base = model.split("_")[0]
    cands = sorted(k for k in drops if re.search(rf"(^|_){re.escape(base)}($|_)", k))
    return drops[cands[0]] if cands else None


# prefijos de items fabricados/cocinados: no los suelta nadie directamente
CRAFTED_PREFIXES = ("steak_", "sandwitch_", "brochette_", "plateau_", "planche_", "lingot_", "chaine_", "monture_",
                    "soupe_", "pave_", "rumsteak_", "lame_", "potion_", "elixir_", "gemme_", "cle_", "viande_preparee",
                    "poisson_grille", "manche_", "pierre_taill", "farine", "pain", "pate", "bouillon", "marin")
# tokens del nombre del modelo que no identifican a la entidad
GENERIC_TOKENS = {"arbre", "minerais", "zone", "de", "peche", "chef", "combattant", "royal", "noir", "desert", "roi",
                  "givre", "osseux", "blinde", "feuillu", "majestueux", "noel", "maudit", "corrompu", "amas", "pic",
                  "jeune", "fraiche", "lac", "racine", "epaisse"}
# sinónimos: token del modelo -> tokens que aparecen en sus drops
SYNONYMS = {"sanglier": ["sanglier"], "taureau": ["taureau"], "renne": ["renne"], "mielaurier": ["mielaurier"],
            "sables": ["ver"], "fourmi": ["fourmi"], "guepe": ["guepe"], "nepenthes": ["nepenthes", "carnivore"]}


def expected_drops(model, kind, resource_items):
    """Estimación de los drops de un modelo por coincidencia de nombres (se sustituye por los datos aprendidos)."""
    if kind not in ("MOB", "RESOURCE"):
        return []
    if model.startswith("zone_peche") or model == "zone_de_peche":
        fish = ("anguille", "brochet", "carpe", "saumon", "truite", "vairon", "poisson_cavernes", "poisson_marais",
                "algues", "botte_peche", "perle_gelatineuse")
        return [k for k, n in resource_items.items() if n in fish]
    tokens = [t for t in model.split("_") if t not in GENERIC_TOKENS and len(t) > 2]
    if model.startswith("minerais_"):
        metal = model[len("minerais_"):]
        return [k for k, n in resource_items.items() if n in (metal, "minerai_" + metal, metal + "_brut")
                or (metal == "charbon" and n == "charbon")]
    if model.startswith("arbre_"):
        wood = model[len("arbre_"):]
        exact = [k for k, n in resource_items.items() if n.endswith("_" + wood) and not n.startswith(CRAFTED_PREFIXES)]
        if exact and not tokens:
            return sorted(exact)
    extra = [s for t in tokens for s in SYNONYMS.get(t, [])]
    tokens = set(tokens + extra)
    out = []
    for k, n in resource_items.items():
        if n.startswith(CRAFTED_PREFIXES):
            continue
        parts = set(n.split("_"))
        if n in tokens or parts & tokens:
            out.append(k)
    return sorted(out)


def main():
    if len(sys.argv) < 2:
        print(__doc__)
        sys.exit(1)
    pack = Pack(sys.argv[1])
    out_path = sys.argv[2] if len(sys.argv) > 2 else "src/main/resources/assets/saoautofarm/catalog.json"

    bones = defaultdict(list)
    for name in pack.names:
        mm = re.match(r"assets/modelengine/items/([^/]+)/(.+)\.json$", name)
        if mm:
            bones[mm.group(1)].append(mm.group(2))

    icons = item_icons(pack)
    # nombre corto del drop -> item id (p.ej. "bois_chene" -> "saoworld:ressources/bois_chene")
    drops = {k.split(":", 1)[1].split("/")[-1]: k for k in icons if k.split(":", 1)[1].startswith("ressources/")}

    resource_items = {k: k.split(":", 1)[1].split("/", 1)[1] for k in icons
                      if k.split(":", 1)[1].startswith("ressources/")}
    models = {}
    for model in sorted(bones):
        c = classify(model)
        entry = {"name": pretty(model), **c}
        icon_item = find_icon(model, drops) if c["type"] in ("MOB", "RESOURCE") else None
        if icon_item:
            entry["iconItem"] = icon_item
            entry["icon"] = icons[icon_item]
        est = expected_drops(model, c["type"], resource_items)
        if est:
            entry["drops"] = est
        models[model] = entry

    catalog = {
        "version": 1,
        "models": models,
        "items": {k: v for k, v in sorted(icons.items())
                  if k.split(":", 1)[1].split("/")[0] in ("ressources", "consommables", "outils", "armes")},
    }
    es = names_es()["items"]
    catalog["itemNames"] = {k: es[k.split("/")[-1]] for k in catalog["items"] if k.split("/")[-1] in es}
    missing = [k for k in catalog["items"] if k.split(":", 1)[1].startswith("ressources/") and k not in catalog["itemNames"]]
    if missing:
        print("Recursos sin traducción:", missing)
    with open(out_path, "w", encoding="utf-8") as f:
        json.dump(catalog, f, ensure_ascii=False, indent=1, sort_keys=True)
    stats = Counter(m["type"] for m in models.values())
    print(f"{len(models)} modelos -> {dict(stats)}; iconos de modelo: "
          f"{sum('icon' in m for m in models.values())}; con drops estimados: "
          f"{sum('drops' in m for m in models.values())}; items: {len(catalog['items'])} -> {out_path}")


if __name__ == "__main__":
    main()
