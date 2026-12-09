# R8 rules of the app module (release build).
#
# Shrinking and optimization stay on, obfuscation is off: the app is open source, so
# renaming hides nothing, and stack traces keep the real class and method names without
# a mapping file per release.
-dontobfuscate

# Keep rules for libraries and for reflection in our own modules are not collected here.
# They sit next to the code that needs them:
#   :platform  platform/consumer-rules.pro
