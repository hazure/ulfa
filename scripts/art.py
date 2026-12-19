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
sdk = Path(next(line.split('=', 1)[1].strip() for line in Path('local.properties').read_text().splitlines()
                if line.startswith('sdk.dir=')))
android = sdk / 'platforms/android-36/android.jar'
classes = (root / 'app/build/tmp/kotlin-classes/debug').resolve()
apk = root / 'app/build/outputs/apk/debug/app-debug.apk'
sources = list(Path('app/src/test').rglob('*.kt'))


def jar(name):
    return str(next(cache.glob('*/*/*/*/' + name + '.jar')))


# Match the APK's D8. Build Tools 35's standalone D8 only reads Kotlin metadata through 2.1.
d8 = jar('builder-8.13.2')
stdlib = jar('kotlin-stdlib-2.3.0')
coroutines = [jar('kotlinx-coroutines-core-jvm-1.10.2'), jar('kotlinx-coroutines-android-1.10.2')]
runtime = str(next((cache.parents[1] / '8.13/transforms').glob('*/transformed/runtime-api.jar')))
compiler = ':'.join([stdlib, jar('kotlin-compiler-embeddable-2.3.0'), jar('kotlin-reflect-1.6.10'),
                     jar('kotlin-script-runtime-2.3.0'), jar('annotations-13.0'), *coroutines])


def run(*args):
    subprocess.run(args, check=True)


with tempfile.TemporaryDirectory(prefix='ua-', dir=Path(os.environ['PREFIX']) / 'tmp/opencode') as tmp:
    work = Path(tmp)
    tests = work / 'tests.jar'
    dex = work / 'tests.zip'
    run('java', '-cp', compiler, 'org.jetbrains.kotlin.cli.jvm.K2JVMCompiler', '-no-stdlib', '-no-reflect',
        '-jvm-target', '17', '-classpath', ':'.join([str(classes), str(android), stdlib, runtime, *coroutines]), f'-Xfriend-paths={classes}',
        '-d', tests, *sources)
    run('java', '-cp', d8, 'com.android.tools.r8.D8', '--min-api', '24', '--lib', android,
        '--classpath', classes, '--classpath', stdlib, '--classpath', coroutines[0], '--classpath', coroutines[1],
        '--classpath', runtime, '--output', dex, tests)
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
