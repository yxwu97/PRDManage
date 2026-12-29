#!/usr/bin/env python3
"""Build immutable PRDManage releases and activate them in the local StackPilot workspace."""
import argparse
from datetime import datetime, timedelta, timezone
import gzip
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import tarfile
import tempfile
from urllib.request import ProxyHandler, build_opener
import xml.etree.ElementTree as ET
import zlib

ROOT = Path(__file__).resolve().parents[1]
FRONT = ROOT / 'prdmanage-frontend'
BACK = ROOT / 'prdmanage-backend'
LOCAL = ROOT / '.local/stackpilot'
RELEASE = ROOT / 'release'
CURRENT = RELEASE / 'current'


def read_json(path):
    return json.loads(path.read_text(encoding='utf-8'))


def digest(path):
    with path.open('rb') as stream:
        checksum = hashlib.sha256()
        for chunk in iter(lambda: stream.read(1024 * 1024), b''):
            checksum.update(chunk)
    return checksum.hexdigest()


def run(*args, cwd=ROOT):
    executable = shutil.which(args[0]) or args[0]
    subprocess.run([executable, *args[1:]], cwd=cwd, check=True)


def build(package, destination):
    version = package['version']
    info = package['releaseInfo']
    if destination.exists():
        raise ValueError('该版本发布包已存在。修改代码请递增版本；继续启用已有发布包请用 --activate-only。')
    project = ET.parse(BACK / 'pom.xml').getroot()
    if project.findtext('{*}version') != version:
        raise ValueError('Maven 和前端版本不一致')
    if not info['changes'] or not all(isinstance(s, str) and s.strip() for s in info['changes']):
        raise ValueError('请填写本次更新内容')
    run('mvn', '-B', '-ntp', 'clean', 'package', cwd=BACK)
    info['releasedAt'] = datetime.now(timezone(timedelta(hours=8))).isoformat(timespec='seconds')
    (FRONT / 'package.json').write_text(json.dumps(package, ensure_ascii=False, indent=2) + '\n')
    run('npm', 'run', 'build', cwd=FRONT)
    with tempfile.TemporaryDirectory(dir=RELEASE, prefix='.build-') as tmp:
        stage = Path(tmp) / destination.name
        stage.mkdir()
        web = stage / 'web'
        shutil.copytree(FRONT / 'dist', web)
        if read_json(web / 'version.json') != {'version': version, **info}:
            raise ValueError('前端发布信息不一致')
        archive = stage / f'prdmanage-frontend-{version}.tar.gz'
        with tarfile.open(archive, 'w:gz') as tar:
            tar.add(web, arcname='.')
        jar = stage / f'prdmanage-backend-{version}.jar'
        shutil.copyfile(BACK / 'target' / jar.name, jar)
        if os.name == 'nt':
            os.link(jar, stage / 'application.jar')
        else:
            (stage / 'application.jar').symlink_to(jar.name)
        migrations = []
        for path in sorted((BACK / 'src/main/resources/db/migration').glob('V*__*.sql')):
            data = b''.join(path.read_bytes().splitlines())
            checksum = zlib.crc32(data)
            migrations.append({'version': path.name[1:].split('__')[0], 'script': path.name,
                               'flywayChecksum': checksum if checksum < 2**31 else checksum - 2**32})
        for path in sorted((BACK / 'src/main/java/db/migration').glob('V*__*.java')):
            migrations.append({'version': path.name[1:].split('__')[0], 'script': 'db.migration.' + path.stem,
                               'flywayChecksum': None})
        manifest = {'release': version, 'createdAt': info['releasedAt'], 'changes': info['changes'],
                    'frontend': {'artifact': archive.name, 'sha256': digest(archive)},
                    'backend': {'artifact': jar.name, 'sha256': digest(jar)},
                    'database': {'migrations': migrations}}
        (stage / 'versions.json').write_text(json.dumps(manifest, ensure_ascii=False, indent=2) + '\n')
        stage.rename(destination)


def point_at(directory):
    with tempfile.TemporaryDirectory(dir=RELEASE, prefix='.switch-') as tmp:
        link = Path(tmp) / 'current'
        link.symlink_to(directory.name)
        os.replace(link, CURRENT)


def snapshot(previous, destination):
    # StackPilot down --wait has closed MySQL and the application. Copy both at the same boundary.
    backups = LOCAL / 'backups'
    backups.mkdir(mode=0o700, exist_ok=True)
    stamp = datetime.now(timezone.utc).strftime('%Y%m%dT%H%M%S%fZ')
    name = f'{previous.name}-before-{destination.name}-{stamp}.tar.gz'
    with tempfile.TemporaryDirectory(dir=backups) as tmp:
        file = Path(tmp) / name
        with tarfile.open(file, 'w:gz', compresslevel=2) as tar:
            for entry in ('mysql-data', 'private-files'):
                tar.add(LOCAL / entry, arcname=entry)
        # Read to EOF to check the gzip trailer before allowing the switch.
        with gzip.open(file, 'rb') as compressed:
            while compressed.read(1024 * 1024):
                pass
        checksum = digest(file)
        file.rename(backups / name)
        (backups / (name + '.sha256')).write_text(f'{checksum}  {name}\n')
    print(f'升级前快照 {backups / name}', flush=True)


def activate(destination):
    program = os.environ.get('STACKPILOT_BIN') or shutil.which('stackpilot') or '/Users/software/StackPilot/dist/stackpilot'
    def status():
        return json.loads(subprocess.check_output([program, 'status', '--output', 'json'], cwd=ROOT))
    before = status()
    if before['systemId'] != 'prdmanage' or before['state'] not in ('running', 'stopped'):
        raise ValueError(f'请核对 PRDManage 的运行状态：{before.get("state")}')
    manifest = read_json(destination / 'versions.json')
    for side in ('backend', 'frontend'):
        artifact = manifest[side]
        if digest(destination / artifact['artifact']) != artifact['sha256']:
            raise ValueError('发布包 SHA-256 不匹配')
    previous = CURRENT.resolve(strict=True) if CURRENT.is_symlink() else None
    running = before['state'] == 'running'
    if running and previous is None:
        raise ValueError('请先为运行中的工作区登记 release/current 回退版本')
    if running:
        run(program, 'down', 'prdmanage', '--wait')
    try:
        if running and previous != destination:
            snapshot(previous, destination)
        point_at(destination)
        if running:
            run(program, 'up', 'prdmanage', '--wait')
            after = status()
            if after['state'] != 'running' or after['instanceId'] == before['instanceId']:
                raise ValueError('StackPilot 未确认新实例就绪')
            web = next(v['port'] for v in after['ports'] if v['logicalName'] == 'web')
            client = build_opener(ProxyHandler({}))
            for route in ('/version.json', '/actuator/health/readiness'):
                with client.open(f'http://127.0.0.1:{web}{route}', timeout=10) as response:
                    result = json.load(response)
                if route == '/version.json' and result != read_json(destination / 'web/version.json'):
                    raise ValueError('运行入口的版本与发布物不一致')
                if route.endswith('readiness') and result.get('status') != 'UP':
                    raise ValueError('后端就绪检查失败')
    except Exception:
        if previous is not None:
            if running and status()['state'] != 'stopped':
                run(program, 'down', 'prdmanage', '--wait')
            point_at(previous)
            if running:
                run(program, 'up', 'prdmanage', '--wait')
        raise
    print(f'已发布 {destination.name}；StackPilot ' + ('已重启并就绪' if running else '保持停止状态'))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    group = parser.add_mutually_exclusive_group()
    group.add_argument('--build-only', action='store_true')
    group.add_argument('--activate-only', action='store_true')
    args = parser.parse_args()
    package = read_json(FRONT / 'package.json')
    version = package['version']
    if not re.fullmatch(r'[0-9]+\.[0-9]+\.[0-9]+', version):
        raise ValueError('请使用三段数字版本号')
    RELEASE.mkdir(exist_ok=True)
    destination = RELEASE / ('v' + version)
    with (RELEASE / '.publish.lock').open('a') as lock:
        if os.name == 'nt':
            import msvcrt
            lock.seek(0)
            msvcrt.locking(lock.fileno(), msvcrt.LK_NBLCK, 1)
        else:
            import fcntl
            fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
        if not args.activate_only:
            build(package, destination)
        if not args.build_only:
            activate(destination)


if __name__ == '__main__':
    main()
