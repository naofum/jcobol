/*
 * Copyright 2026 Naofumi Fukue
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.github.naofum.jcobol.compiler.migrate;

import io.github.naofum.jcobol.compiler.CompilerException;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;

/**
 * Converts text files between character sets without changing line endings.
 */
public final class CharsetMigrator {

    /** Creates a charset migrator. */
    public CharsetMigrator() {
    }

    /**
     * Converts a file from one charset to another and writes it, under the same file name, to the
     * output directory. Malformed or unmappable characters are rejected.
     *
     * @param source the file to convert
     * @param outputDirectory the directory receiving the converted file; created if missing
     * @param from the charset of the source file
     * @param to the charset of the converted file
     * @return the path of the converted file
     * @throws CompilerException if the file cannot be read, decoded, encoded, or written
     */
    public Path migrate(Path source, Path outputDirectory, Charset from, Charset to) {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(outputDirectory, "outputDirectory");
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(to, "to");
        try {
            byte[] input = Files.readAllBytes(source);
            String text;
            try {
                text = from.newDecoder()
                        .onMalformedInput(CodingErrorAction.REPORT)
                        .onUnmappableCharacter(CodingErrorAction.REPORT)
                        .decode(ByteBuffer.wrap(input))
                        .toString();
            } catch (CharacterCodingException e) {
                throw new CompilerException(
                        "Cannot decode " + source + " as " + from.name(), e);
            }
            ByteBuffer encoded;
            try {
                encoded = to.newEncoder()
                        .onMalformedInput(CodingErrorAction.REPORT)
                        .onUnmappableCharacter(CodingErrorAction.REPORT)
                        .encode(CharBuffer.wrap(text));
            } catch (CharacterCodingException e) {
                throw new CompilerException(
                        "Cannot encode " + source + " as " + to.name(), e);
            }
            Path output = outputDirectory.resolve(source.getFileName());
            Path parent = output.toAbsolutePath().getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            byte[] bytes = new byte[encoded.remaining()];
            encoded.get(bytes);
            Files.write(output, bytes);
            return output;
        } catch (IOException e) {
            throw new CompilerException(
                    "Cannot migrate " + source + " (" + e.getMessage() + ")", e);
        }
    }
}
