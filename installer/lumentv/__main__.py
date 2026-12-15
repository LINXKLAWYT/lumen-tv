import sys

if __name__ == "__main__":
    args = sys.argv[1:]
    if not args or args == ["--browser"]:
        from .webapp import main
        sys.exit(main(args))
    from .cli import main as cli
    sys.exit(cli())
