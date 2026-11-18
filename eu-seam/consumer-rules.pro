# eu-seam's provider finds each app's offers by the class name in its
# manifest meta-data (com.eumeter.seam.offers): keep those classes and their
# no-argument constructor through R8.
-keep class * implements com.eumeter.seam.EuOffers { <init>(); }
-keep class com.eumeter.seam.EuFamilyProvider { *; }
