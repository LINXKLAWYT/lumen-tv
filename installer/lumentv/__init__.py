"""Lumen TV: clean an Android TV and install the Lumen TV launcher."""
try:
    from ._version import __version__   # written by the release workflow from the tag
except ImportError:
    __version__ = "0.0.0-dev"
