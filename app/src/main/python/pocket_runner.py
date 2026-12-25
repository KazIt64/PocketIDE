"""Bridges a user Python script to PocketIDE's EngineControl (stdin/stdout/stderr)."""

import builtins
import os
import sys
import traceback


class _Stream:
    def __init__(self, write_fn):
        self._write = write_fn
        self.encoding = "utf-8"
        self.errors = "replace"

    def write(self, s):
        if not isinstance(s, str):
            s = str(s)
        if s:
            self._write(s)
        return len(s)

    def writelines(self, lines):
        for line in lines:
            self.write(line)

    def flush(self):
        pass

    def isatty(self):
        return False

    def fileno(self):
        raise OSError("unsupported")

    def close(self):
        pass

    @property
    def closed(self):
        return False


class _Stdin:
    def __init__(self, control):
        self._control = control
        self.encoding = "utf-8"

    def readline(self, size=-1):
        line = self._control.readLine()
        if line is None:
            return ""
        text = line + "\n"
        if size is not None and size >= 0:
            text = text[:size]
        return text

    def read(self, size=-1):
        chunks = []
        total = 0
        while True:
            line = self._control.readLine()
            if line is None:
                break
            chunk = line + "\n"
            chunks.append(chunk)
            total += len(chunk)
            if size is not None and size >= 0 and total >= size:
                break
        text = "".join(chunks)
        if size is not None and size >= 0:
            text = text[:size]
        return text

    def readlines(self, hint=-1):
        lines = []
        while True:
            line = self.readline()
            if not line:
                break
            lines.append(line)
        return lines

    def __iter__(self):
        return self

    def __next__(self):
        line = self.readline()
        if not line:
            raise StopIteration
        return line

    def isatty(self):
        return False

    def flush(self):
        pass

    def close(self):
        pass


def run(control, path, content, args, workspace):
    """Executes `content` as a fresh __main__ module and returns the exit code."""
    old_stdout, old_stderr, old_stdin = sys.stdout, sys.stderr, sys.stdin
    old_argv = list(sys.argv)
    old_cwd = None
    added_paths = []
    sys.stdout = _Stream(control.writeStdout)
    sys.stderr = _Stream(control.writeStderr)
    sys.stdin = _Stdin(control)
    exit_code = 0
    try:
        if workspace:
            try:
                old_cwd = os.getcwd()
            except Exception:
                old_cwd = None
            try:
                os.chdir(workspace)
                os.environ["PWD"] = workspace
            except Exception:
                pass
        src_dir = os.path.dirname(path)
        for extra in (src_dir, workspace):
            if extra and extra not in sys.path:
                sys.path.insert(0, extra)
                added_paths.append(extra)
        sys.argv = [path] + [str(a) for a in (args or [])]
        namespace = {
            "__name__": "__main__",
            "__file__": path,
            "__package__": None,
            "__builtins__": builtins,
            "__doc__": None,
        }
        try:
            compiled = compile(content, path, "exec")
            exec(compiled, namespace)
        except SystemExit as exc:
            value = exc.code
            if value is None:
                exit_code = 0
            elif isinstance(value, int):
                exit_code = value
            else:
                sys.stderr.write(str(value) + "\n")
                exit_code = 1
        except KeyboardInterrupt:
            exit_code = 130
        except BaseException:
            traceback.print_exc()
            exit_code = 1
    except Exception:
        try:
            traceback.print_exc()
        except Exception:
            pass
        exit_code = 1
    finally:
        try:
            sys.stdout.flush()
            sys.stderr.flush()
        except Exception:
            pass
        sys.stdout, sys.stderr, sys.stdin = old_stdout, old_stderr, old_stdin
        sys.argv = old_argv
        for extra in added_paths:
            try:
                sys.path.remove(extra)
            except ValueError:
                pass
        if old_cwd:
            try:
                os.chdir(old_cwd)
            except Exception:
                pass
    return exit_code
