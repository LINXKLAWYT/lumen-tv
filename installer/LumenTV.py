"""Lumen TV app entry point (PyInstaller).

  LumenTV                 the window
  LumenTV --browser       the same interface in the system browser
  LumenTV --host IP ...   the terminal version (see lumentv/cli.py)
"""
import sys

if __name__ == "__main__":
    args = sys.argv[1:]
    if not args or args == ["--browser"]:
        from lumentv.webapp import main
        sys.exit(main(args))
    from lumentv.cli import main as cli
    sys.exit(cli())
