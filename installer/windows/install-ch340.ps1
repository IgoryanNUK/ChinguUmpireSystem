try {
    $p = Start-Process "$env:SystemRoot\System32\pnputil.exe" -Verb RunAs -ArgumentList ('/add-driver "' + $env:CUS_DRIVER_INF + '" /install') -Wait -PassThru -WindowStyle Hidden -ErrorAction Stop
    exit $p.ExitCode
} catch { exit 1 }
