import sys

from .cli import main as cli
from .gui import main as gui

if __name__ == "__main__":
    # No arguments: the window. Any argument: the terminal version.
    sys.exit(cli() if len(sys.argv) > 1 else gui())
