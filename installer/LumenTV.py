"""Entry point for PyInstaller: python LumenTV.py (window) or python LumenTV.py --host IP probe (terminal)."""
import sys

from lumentv.cli import main as cli
from lumentv.gui import main as gui

if __name__ == "__main__":
    sys.exit(cli() if len(sys.argv) > 1 else gui())
