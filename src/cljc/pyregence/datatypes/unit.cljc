(ns pyregence.datatypes.unit
  "The units PyreCast measures in, each named once, however agencies spell it.")

(def degrees-celsius
  "Temperature in degrees Celsius."
  ::degrees-celsius)

(def percent
  "A proportion in hundredths, such as relative humidity."
  ::percent)

(def kilometres-per-hour
  "Speed in kilometres per hour, such as wind speed."
  ::kilometres-per-hour)

(def degrees-of-arc
  "An angle in degrees, such as the direction the wind blows from."
  ::degrees-of-arc)

(def hectopascals
  "Pressure in hectopascals."
  ::hectopascals)

(def pascals
  "Pressure in pascals."
  ::pascals)

(def millimetres
  "Length in millimetres, such as an amount of precipitation."
  ::millimetres)

(def centimetres
  "Length in centimetres, such as a depth of snow."
  ::centimetres)

(def metres
  "Length in metres, such as visibility."
  ::metres)

(def kilograms-per-square-metre
  "Mass per area in kilograms per square metre, such as a snow water
   equivalent."
  ::kilograms-per-square-metre)

(def unrecognized
  "A unit spelled in a way PyreCast has not learned, so its value cannot be
   shown in any unit with confidence."
  ::unrecognized)