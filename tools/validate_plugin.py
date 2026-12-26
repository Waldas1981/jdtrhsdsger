#!/usr/bin/env python3
"""Static checks for the Reliquary plugin that do NOT need a JDK or a server.

This is not a compiler. It catches the mistakes that actually happen when hand-writing a
Bukkit/Paper plugin and cannot be checked here any other way:

  * plugin.yml / config.yml are valid YAML and have the required fields
  * every permission referenced in Java code exists in plugin.yml (and vice versa)
  * every config path read in code exists in config.yml
  * the command the plugin registers exists in plugin.yml
  * only JDK / Paper / Adventure / project packages are imported (no accidental deps)
  * no System.out/System.err debugging, no empty catch blocks, no TODO stubs in abilities
  * package declarations match directory layout, class name matches file name

Run: python3 tools/validate_plugin.py
Exit code 0 = clean, 1 = problems.
"""
from __future__ import annotations

import re
import sys
from pathlib import Path

try:
    import yaml
except ImportError:
    sys.exit('PyYAML is required: pip install pyyaml')

ROOT = Path(__file__).resolve().parent.parent
SRC = ROOT / 'src' / 'main' / 'java'
RES = ROOT / 'src' / 'main' / 'resources'

errors: list[str] = []
warnings: list[str] = []

ALLOWED_IMPORT_PREFIXES = (
    'java.', 'javax.',
    # jdk.httpserver ships with every JDK 25 - it is how the plugin serves the bundled resource
    # pack without adding a web-server dependency. No download, no shading.
    'com.sun.net.httpserver.',
    'org.bukkit.', 'io.papermc.', 'com.destroystokyo.',
    'net.kyori.', 'org.jetbrains.annotations.',
    # JOML is not a new dependency: paper-api declares org.joml:joml, because Bukkit's own
    # org.bukkit.util.Transformation takes Vector3f/Quaternionf in its constructor. Any plugin that
    # poses a display entity has to import it, and the server bundles it at runtime.
    'org.joml.',
    'dev.reliquary.',
)


def java_files() -> list[Path]:
    return sorted(SRC.rglob('*.java'))


def read(path: Path) -> str:
    return path.read_text(encoding='utf-8')


def load_yaml(path: Path):
    try:
        return yaml.safe_load(read(path))
    except Exception as exc:
        errors.append(f'{path.relative_to(ROOT)}: invalid YAML ({exc})')
        return None


def check_package_layout():
    for file in java_files():
        text = read(file)
        match = re.search(r'^package\s+([\w.]+);', text, re.MULTILINE)
        if not match:
            errors.append(f'{file.relative_to(ROOT)}: no package declaration')
            continue
        package = match.group(1)
        expected = file.parent.relative_to(SRC).as_posix().replace('/', '.')
        if package != expected:
            errors.append(f'{file.relative_to(ROOT)}: package {package} does not match directory {expected}')
        class_name = file.stem
        if not re.search(rf'\b(class|interface|enum|record)\s+{re.escape(class_name)}\b', text):
            errors.append(f'{file.relative_to(ROOT)}: no type named {class_name} (file name must match)')


def check_imports():
    for file in java_files():
        for line in read(file).splitlines():
            line = line.strip()
            if not line.startswith('import '):
                continue
            target = line.removeprefix('import ').removeprefix('static ').rstrip(';').strip()
            if not target.startswith(ALLOWED_IMPORT_PREFIXES):
                errors.append(f'{file.relative_to(ROOT)}: import {target} is outside the '
                              f'JDK/Paper/Adventure/project set (would need a new dependency)')


def check_plugin_yml(plugin):
    if plugin is None:
        return
    for field in ('name', 'version', 'main', 'api-version'):
        if field not in plugin:
            errors.append(f'plugin.yml: missing required field "{field}"')
    main = plugin.get('main', '')
    main_path = SRC / (main.replace('.', '/') + '.java')
    if not main_path.exists():
        errors.append(f'plugin.yml: main class {main} has no source file at {main_path.relative_to(ROOT)}')
    api = str(plugin.get('api-version', ''))
    if not re.fullmatch(r'\d+\.\d+(\.\d+)?', api):
        warnings.append(f'plugin.yml: api-version "{api}" does not look like 26.3 / 26.4')
    if 'commands' not in plugin:
        errors.append('plugin.yml: no commands declared')
    if 'permissions' not in plugin:
        warnings.append('plugin.yml: no permissions declared')


def check_permissions(plugin):
    if plugin is None:
        return
    declared = set((plugin.get('permissions') or {}).keys())
    used: set[str] = set()
    # Prefixes built at run time, e.g. "reliquary.item.mjolnir." + ability. Anything declared under
    # such a prefix counts as used, and anything used under it counts as declared.
    prefixes: set[str] = set()
    for file in java_files():
        source = read(file)
        used.update(re.findall(r'"(reliquary\.[a-z0-9_.]+)"', source))
        prefixes.update(re.findall(r'"(reliquary\.[a-z0-9_.]+\.)"\s*\+', source))

    def covered_by_prefix(perm):
        return any(perm.startswith(prefix) for prefix in prefixes)

    missing = sorted(p for p in used - declared if not covered_by_prefix(p))
    for perm in missing:
        errors.append(f'permission "{perm}" is used in code but not declared in plugin.yml')
    unused = sorted(p for p in declared - used if not covered_by_prefix(p))
    for perm in unused:
        warnings.append(f'permission "{perm}" is declared in plugin.yml but never checked in code')
    for prefix in sorted(prefixes):
        if not any(perm.startswith(prefix) for perm in declared):
            errors.append(f'code checks permissions under "{prefix}" but plugin.yml declares none')


def check_commands(plugin, sources: str):
    if plugin is None:
        return
    declared = set((plugin.get('commands') or {}).keys())
    for name in re.findall(r'getCommand\("([^"]+)"\)', sources):
        if name not in declared:
            errors.append(f'code registers command "{name}" which plugin.yml does not declare')
    if not any(cmd in sources for cmd in declared):
        warnings.append('plugin.yml declares commands that the code never looks up')


def check_config_paths(config):
    if config is None:
        return
    flattened: set[str] = set()

    def walk(node, prefix=''):
        if isinstance(node, dict):
            for key, value in node.items():
                path = f'{prefix}{key}'
                if isinstance(value, dict):
                    walk(value, path + '.')
                elif isinstance(value, list):
                    flattened.add(path)
                else:
                    flattened.add(path)

    walk(config)

    # paths written as `base + "suffix"` are relative to items.mjolnir; plain literals are absolute
    config_source = read(SRC / 'dev' / 'reliquary' / 'config' / 'ReliquaryConfig.java')
    relative = sorted(set(re.findall(r'\bbase\s*\+\s*"([^"]+)"', config_source)))
    absolute = sorted({m for m in re.findall(r'cfg\.get\w+\("([^"]+)"', config_source) if '.' in m})

    for suffix in relative:
        if f'items.mjolnir.{suffix}' not in flattened:
            errors.append(f'config.yml has no key for "items.mjolnir.{suffix}" read by ReliquaryConfig')
    for path in absolute:
        if path not in flattened:
            errors.append(f'config.yml has no key for "{path}" read by ReliquaryConfig')

    for path in ('items.mjolnir.model', 'worthy.claim-window-ms', 'resource-pack.url', 'disabled-worlds'):
        if path not in flattened:
            errors.append(f'config.yml is missing "{path}"')


def check_code_hygiene():
    for file in java_files():
        text = read(file)
        rel = file.relative_to(ROOT)
        if 'System.out.' in text or 'System.err.' in text:
            errors.append(f'{rel}: uses System.out/System.err - use the plugin logger')
        if re.search(r'catch\s*\([^)]*\)\s*\{\s*\}', text):
            errors.append(f'{rel}: empty catch block')
        if re.search(r'\bTODO\b|\bFIXME\b', text):
            warnings.append(f'{rel}: contains TODO/FIXME - do not ship as finished')
        if 'printStackTrace' in text:
            warnings.append(f'{rel}: printStackTrace is not useful to server admins - log a message instead')



# Particles that raise IllegalArgumentException at runtime when spawned without their data argument.
# This is not a compile error, which is exactly why it shipped once: DRAGON_BREATH crashed every
# tick of Meteor on a live server. spawnParticle(Particle, Location, count, x, y, z, extra) is seven
# arguments; the data overload adds an eighth.
DATA_REQUIRED_PARTICLES = {
    'DUST', 'DUST_COLOR_TRANSITION', 'ITEM', 'BLOCK', 'BLOCK_MARKER', 'FALLING_DUST', 'VIBRATION',
    'SCULK_CHARGE', 'SHRIEK', 'ENTITY_EFFECT', 'FLASH', 'DRAGON_BREATH', 'TRAIL',
}


def _split_args(text):
    """Split a Java argument list on top-level commas."""
    args, depth, current = [], 0, []
    for char in text:
        if char in '([{':
            depth += 1
        elif char in ')]}':
            depth -= 1
        if char == ',' and depth == 0:
            args.append(''.join(current).strip())
            current = []
        else:
            current.append(char)
    if ''.join(current).strip():
        args.append(''.join(current).strip())
    return args


def check_particle_data(java_sources):
    """Every spawnParticle for a data-requiring particle must pass that data."""
    import re

    for path, source in java_sources:
        for match in re.finditer(r'spawnParticle\s*\(', source):
            start = match.end()
            depth, index = 1, start
            while index < len(source) and depth:
                if source[index] == '(':
                    depth += 1
                elif source[index] == ')':
                    depth -= 1
                index += 1
            args = _split_args(source[start:index - 1])
            if not args:
                continue
            first = args[0].split('.')[-1]
            if first in DATA_REQUIRED_PARTICLES and len(args) < 8:
                line = source[:match.start()].count('\n') + 1
                errors.append(f'{path}:{line}: Particle.{first} needs its data argument '
                              f'(add the 8th argument to spawnParticle) - it throws at runtime '
                              f'otherwise')


def read_java_sources():
    root = Path(__file__).resolve().parent.parent / 'src' / 'main' / 'java'
    return [(str(p.relative_to(root.parent.parent)), p.read_text()) for p in sorted(root.rglob('*.java'))]


def main() -> int:
    plugin = load_yaml(RES / 'plugin.yml')
    config = load_yaml(RES / 'config.yml')
    sources = '\n'.join(read(f) for f in java_files())

    check_package_layout()
    check_imports()
    check_plugin_yml(plugin)
    check_permissions(plugin)
    check_commands(plugin, sources)
    check_config_paths(config)
    check_code_hygiene()
    check_particle_data(read_java_sources())

    for warn in warnings:
        print(f'WARN  {warn}')
    for err in errors:
        print(f'ERROR {err}')
    if errors:
        print(f'\n{len(errors)} error(s), {len(warnings)} warning(s)')
        return 1
    print(f'\nstatic checks OK ({len(java_files())} java files, {len(warnings)} warning(s))')
    return 0


if __name__ == '__main__':
    sys.exit(main())
