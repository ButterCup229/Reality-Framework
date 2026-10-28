using System;
using System.Diagnostics;
using System.IO;
using System.Threading;
using System.Threading.Tasks;

namespace RealityTooling {
    public class ManagedProcess : IDisposable {
        public Process Process { get; private set; }
        public Task CopyStdoutTask { get; private set; }
        public Task CopyStderrTask { get; private set; }
        public bool DrainTimedOut { get; private set; }
        public Exception StreamException { get; private set; }
        private FileStream _stdoutFs;
        private FileStream _stderrFs;

        public static ManagedProcess Start(string fileName, string arguments, string stdoutPath, string stderrPath) {
            var mp = new ManagedProcess();
            try {
                var dir = Path.GetDirectoryName(stdoutPath);
                if (!string.IsNullOrEmpty(dir) && !Directory.Exists(dir)) {
                    Directory.CreateDirectory(dir);
                }
                var errDir = Path.GetDirectoryName(stderrPath);
                if (!string.IsNullOrEmpty(errDir) && !Directory.Exists(errDir)) {
                    Directory.CreateDirectory(errDir);
                }

                mp._stdoutFs = new FileStream(stdoutPath, FileMode.Create, FileAccess.Write, FileShare.ReadWrite);
                mp._stderrFs = new FileStream(stderrPath, FileMode.Create, FileAccess.Write, FileShare.ReadWrite);

                var psi = new ProcessStartInfo {
                    FileName = fileName,
                    Arguments = arguments,
                    UseShellExecute = false,
                    CreateNoWindow = true,
                    RedirectStandardOutput = true,
                    RedirectStandardError = true
                };

                mp.Process = new Process { StartInfo = psi };
                mp.Process.Start();

                mp.CopyStdoutTask = Task.Run(() => {
                    try {
                        mp.Process.StandardOutput.BaseStream.CopyTo(mp._stdoutFs);
                    } catch (Exception ex) {
                        mp.StreamException = ex;
                        throw;
                    }
                });

                mp.CopyStderrTask = Task.Run(() => {
                    try {
                        mp.Process.StandardError.BaseStream.CopyTo(mp._stderrFs);
                    } catch (Exception ex) {
                        mp.StreamException = ex;
                        throw;
                    }
                });

                return mp;
            } catch {
                mp.Dispose();
                throw;
            }
        }

        public bool WaitForExit(int timeoutMilliseconds) {
            bool exited = Process.WaitForExit(timeoutMilliseconds);
            if (exited) {
                try {
                    bool drained = Task.WaitAll(new[] { CopyStdoutTask, CopyStderrTask }, 3000);
                    if (!drained) {
                        DrainTimedOut = true;
                    }
                } catch (AggregateException ae) {
                    StreamException = ae.InnerException ?? ae;
                } catch (Exception ex) {
                    StreamException = ex;
                }
                if (StreamException == null) {
                    if (CopyStdoutTask != null && CopyStdoutTask.IsFaulted) {
                        StreamException = CopyStdoutTask.Exception.InnerException ?? CopyStdoutTask.Exception;
                    } else if (CopyStderrTask != null && CopyStderrTask.IsFaulted) {
                        StreamException = CopyStderrTask.Exception.InnerException ?? CopyStderrTask.Exception;
                    }
                }
            }
            return exited;
        }

        public void Kill() {
            try {
                if (!Process.HasExited) {
                    Process.Kill();
                }
            } catch {}
        }

        public void Dispose() {
            try {
                if (_stdoutFs != null) {
                    _stdoutFs.Flush();
                    _stdoutFs.Dispose();
                    _stdoutFs = null;
                }
            } catch {}
            try {
                if (_stderrFs != null) {
                    _stderrFs.Flush();
                    _stderrFs.Dispose();
                    _stderrFs = null;
                }
            } catch {}
            try {
                if (Process != null) {
                    Process.Dispose();
                    Process = null;
                }
            } catch {}
        }
    }
}
