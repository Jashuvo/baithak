# Baithak

README.md says what it is for. docs/INSIDE.md says how it works, what each folder is, and how to build, pack and test without the Android SDK. Before a file goes out, `tools/opens.sh` has to open the packed one.

## Code navigation (graphify)
Query the graph before reading files: `graphify query "<question>"`, `graphify path A B`, `graphify explain X`.
GRAPH_REPORT.md only for broad architecture. Open source files only for the lines you will edit.
Refresh after code changes / git pull: `graphify update .`
