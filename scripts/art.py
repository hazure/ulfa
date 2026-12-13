"""Compile only test code with the cached toolchain, then load production classes from the APK."""
from pathlib import Path
import os
import shutil
import subprocess
import sys
import tarfile
import tempfile
import zipfile

root = Path(__file__).resolve().parents[1]
os.chdir(root)
cache = Path.home() / '.gradle/caches/modules-2/files-2.1'
sdk = Path(os.environ['PREFIX']) / 'opt/android-sdk'
android = sdk / 'platforms/android-34/android.jar'
d8 = sdk / 'build-tools/34.0.0/lib/d8.jar'
classes = (root / 'app/build/tmp/kotlin-classes/debug').resolve()
apk = root / 'app/build/outputs/apk/debug/app-debug.apk'
sources = list(Path('app/src/test').rglob('*.kt'))


def jar(name):
    return str(next(cache.glob('*/*/*/*/' + name + '.jar')))


stdlib = jar('kotlin-stdlib-1.9.24')
coroutines = [jar('kotlinx-coroutines-core-jvm-1.8.1'), jar('kotlinx-coroutines-android-1.8.1')]
compiler = ':'.join([stdlib, jar('kotlin-compiler-embeddable-1.9.24'), jar('kotlin-reflect-1.9.22'),
                     jar('kotlin-script-runtime-1.9.24'), jar('trove4j-1.0.20200330'), jar('annotations-13.0')])


def run(*args):
    subprocess.run(args, check=True)


with tempfile.TemporaryDirectory(prefix='ua-', dir=Path(os.environ['PREFIX']) / 'tmp/opencode') as tmp:
    work = Path(tmp)
    tests = work / 'tests.jar'
    dex = work / 'tests.zip'
    run('java', '-cp', compiler, 'org.jetbrains.kotlin.cli.jvm.K2JVMCompiler', '-no-stdlib', '-no-reflect',
        '-jvm-target', '17', '-classpath', ':'.join([str(classes), str(android), stdlib, *coroutines]), f'-Xfriend-paths={classes}',
        '-d', tests, *sources)
    run('java', '-cp', d8, 'com.android.tools.r8.D8', '--min-api', '24', '--lib', android,
        '--classpath', classes, '--classpath', stdlib, '--classpath', coroutines[0], '--classpath', coroutines[1],
        '--output', dex, tests)
    dex.chmod(0o400)
    readonly = work / 'app.apk'
    shutil.copyfile(apk, readonly)
    readonly.chmod(0o400)
    for suffix, mode in [('tar', 'w'), ('tgz', 'w:gz'), ('tar.gz', 'w:gz'), ('zip', None)]:
        dest = work / ('unity.' + suffix)
        names = ['Title.exe', 'Title_Data/app.info', 'UnityPlayer.dll']
        if mode:
            with tarfile.open(dest, mode) as archive:
                for name in names:
                    archive.addfile(tarfile.TarInfo('wrapper/' + name))
        else:
            with zipfile.ZipFile(dest, 'w') as archive:
                for name in names:
                    archive.writestr('wrapper/' + name, b'')
    for kind, entry in [('hard', tarfile.LNKTYPE), ('soft', tarfile.SYMTYPE), ('escape', tarfile.REGTYPE)]:
        with tarfile.open(work / (kind + '.tar'), 'w') as archive:
            info = tarfile.TarInfo('../escape' if kind == 'escape' else 'link')
            info.type = entry
            if kind != 'escape':
                info.linkname = 'target'
            archive.addfile(info)
    with zipfile.ZipFile(work / 'soft.zip', 'w') as archive:
        info = zipfile.ZipInfo('link')
        info.external_attr = 0o120777 << 16
        archive.writestr(info, 'target')
    # app_process registers the framework JNI methods used by Bitmap and ColorSpace.
    subprocess.run(['/system/bin/app_process', '-Xmx768m', work, 'io.ulfa.launcher.ChecksKt', work,
                    *[Path(p).resolve() for p in sys.argv[1:]]], check=True,
                   env={**os.environ, 'CLASSPATH': f'{dex}:{readonly}'})
