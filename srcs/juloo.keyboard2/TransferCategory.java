package juloo.keyboard2;

/** Portable groups. Names are stable wire identifiers, never translated labels. */
enum TransferCategory
{
  SETTINGS(R.string.transfer_settings),
  LAYOUTS(R.string.transfer_layouts),
  APP_RULES(R.string.transfer_app_rules),
  APP_SELECTIONS(R.string.transfer_app_selections),
  EXCLUSIONS(R.string.transfer_exclusions),
  WORDS(R.string.transfer_vocabulary),
  DICTIONARY_CHOICES(R.string.transfer_choices),
  DICTIONARIES(R.string.transfer_files);

  final int label;

  TransferCategory(int label) { this.label = label; }
}
