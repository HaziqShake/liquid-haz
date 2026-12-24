/**
 * LiquidTabs only uses React Navigation's native tab controller on iOS.
 * Android renders the custom liquid glass navbar and never imports the
 * native navigator, so keep react-native-screens out of the Android build.
 * The iOS implementation still autolinks normally.
 */
module.exports = {
  dependencies: {
    'react-native-screens': {
      platforms: {
        android: null,
      },
    },
  },
};
