"""Re-encode the bundled original Android sounds for iOS after changing a track."""
from pathlib import Path
import subprocess

ROOT = Path(__file__).resolve().parents[2]
SOURCE = ROOT / 'app/src/main/res/raw'
TARGET = ROOT / 'iosApp/StarReader/Ambience'

def convert():
    TARGET.mkdir(parents=True, exist_ok=True)
    for audio in sorted(SOURCE.glob('*.ogg')):
        destination = TARGET / (audio.stem + '.m4a')
        subprocess.run(['ffmpeg', '-nostdin', '-loglevel', 'error', '-y', '-i', str(audio),
                        '-map_metadata', '-1', '-map', '0:a:0', '-c:a', 'aac',
                        '-b:a', '88k', '-movflags', '+faststart', str(destination)], check=True)


if __name__ == '__main__':
    convert()
