# Ride Companion release shrinking (R8).
# Views named in XML layouts, the manifest's services and receivers, and view binding are kept automatically.

# Settings store enum names (Look, SafetyLevel) and read them back with valueOf().
-keepclassmembers enum app.ridecompanion.** { *; }

# Readable stack traces in crash reports.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
