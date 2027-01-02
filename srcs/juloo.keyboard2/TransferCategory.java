package juloo.keyboard2;

/** Portable groups. Names are stable wire identifiers, never translated labels. */
enum TransferCategory
{
  SETTINGS(R.string.transfer_settings),
  LAYOUTS(R.string.transfer_layouts),
  EXCLUSIONS(R.string.transfer_exclusions),
  WORDS(R.string.transfer_vocabulary),
  DICTIONARY_CHOICES(R.string.transfer_choices),
  DICTIONARIES(R.string.transfer_files);

  final int label;

  TransferCategory(int label) { this.label = label; }
}
