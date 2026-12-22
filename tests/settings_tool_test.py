#!/usr/bin/env python3
"""tools/settings.py against a stand-in adb: a TV that keeps adb out of Android/data (Android 11, Fire OS 8), so the
file goes through the app's provider (BackupFile), and one that lets it in."""
import os
import subprocess
import sys
import tempfile

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
FAKE_ADB = r'''#!/usr/bin/env python3
import os, sys
tv = os.environ['FAKE_TV']
closed = os.path.exists(os.path.join(tv, 'closed'))
a = sys.argv[1:]
if a[:1] == ['connect']:
    print('connected to ' + a[1]); sys.exit(0)
if a[:1] == ['-s']: a = a[2:]
line = ' '.join(a)
stored, staged = os.path.join(tv, 'settings.json'), os.path.join(tv, 'staged')
def copy(src, dst):
    with open(src, 'rb') as f: data = f.read()
    with open(dst, 'wb') as f: f.write(data)
if a[:4] == ['shell', 'pm', 'list', 'packages']:
    print('package:io.freemytv')
elif a[0] in ('push', 'pull') and '/sdcard/Android/data/' in line:
    if closed or (a[0] == 'pull' and not os.path.exists(stored)):
        sys.stderr.write('adb: error: Permission denied\n'); sys.exit(1)
    copy(*((a[1], stored) if a[0] == 'push' else (stored, a[2])))
elif a[0] == 'push':
    copy(a[1], staged)
elif a[0] == 'shell' and a[1].startswith('content write'):
    copy(staged, stored)
elif a[:3] == ['exec-out', 'content', 'read']:
    if not os.path.exists(stored):
        print('Error while accessing provider:io.freemytv.backup'); sys.exit(1)
    with open(stored, 'rb') as f: sys.stdout.buffer.write(f.read())
'''


def run(tv, *args):
    env = dict(os.environ, FAKE_TV=tv, PATH=os.path.join(tv, 'bin') + os.pathsep + os.environ['PATH'])
    return subprocess.run([sys.executable, os.path.join(ROOT, 'tools', 'settings.py'), '192.0.2.1'] + list(args),
                          capture_output=True, text=True, env=env, cwd=tv)


def main():
    checks = 0
    for closed in (False, True):
        with tempfile.TemporaryDirectory() as tv:
            os.mkdir(os.path.join(tv, 'bin'))
            adb = os.path.join(tv, 'bin', 'adb')
            with open(adb, 'w') as f:
                f.write(FAKE_ADB)
            os.chmod(adb, 0o755)
            if closed:
                open(os.path.join(tv, 'closed'), 'w').close()
            mine = os.path.join(tv, 'mine.json')
            with open(mine, 'w') as f:
                f.write('{"freemytv": 1, "settings": {"theme": "dark"}}')
            r = run(tv, 'pull', 'none.json')
            assert r.returncode == 1 and 'Export settings' in r.stdout, r.stdout + r.stderr
            r = run(tv, 'push', mine)
            assert r.returncode == 0 and 'Sent.' in r.stdout, r.stdout + r.stderr
            with open(os.path.join(tv, 'settings.json')) as f, open(mine) as g:
                assert f.read() == g.read()
            r = run(tv, 'pull', 'back.json')
            assert r.returncode == 0, r.stdout + r.stderr
            with open(os.path.join(tv, 'back.json')) as f, open(mine) as g:
                assert f.read() == g.read()
            with open(os.path.join(tv, 'bad.json'), 'w') as f:
                f.write('{"settings": 3}')
            r = run(tv, 'push', 'bad.json')
            assert r.returncode == 1 and 'not a Free My TV settings file' in r.stdout, r.stdout + r.stderr
            checks += 4
    print('settings.py: %d checks passed' % checks)


if __name__ == '__main__':
    main()
