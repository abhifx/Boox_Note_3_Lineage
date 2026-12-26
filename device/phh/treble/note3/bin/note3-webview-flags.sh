#!/system/bin/sh
# Note 3 E-Ink: WebView on userdebug builds reads its command line from this file.
# Smooth scrolling and elastic overscroll emit animated intermediate frames.
# Keep any user-customized file untouched.
file=/data/local/tmp/webview-command-line
if [ ! -e "$file" ]; then
    printf '_ --disable-smooth-scrolling --disable-features=ElasticOverscroll\n' > "$file"
    chmod 0644 "$file"
    chown shell:shell "$file"
fi
