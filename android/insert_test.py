import sys

with open('D:/procraft-main/crates/core/src/layers.rs', 'r', encoding='utf-8') as f:
    text = f.read()

with open('D:/procraft-main/crates/core/src/layers_test_append.rs', 'r', encoding='utf-8') as f:
    test_code = f.read()

text = text[:-2] + test_code + '}\n'

with open('D:/procraft-main/crates/core/src/layers.rs', 'w', encoding='utf-8') as f:
    f.write(text)
