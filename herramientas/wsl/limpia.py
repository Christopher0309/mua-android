import sys, re
t = sys.stdin.read()
t = re.sub(r"\n*Co-Authored-By: Claude[^\n]*\n?", "\n", t)
sys.stdout.write(t.rstrip() + "\n")
