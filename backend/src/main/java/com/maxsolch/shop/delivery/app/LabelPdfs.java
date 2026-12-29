package com.maxsolch.shop.delivery.app;

import org.apache.pdfbox.io.IOUtils;
import org.apache.pdfbox.io.RandomAccessReadBuffer;
import org.apache.pdfbox.multipdf.PDFMergerUtility;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;

/** Label files of several cabinets as one: the printer gets a single job. */
final class LabelPdfs {

    private LabelPdfs() {
    }

    /** One file is passed on as NP sent it. */
    static byte[] merge(List<byte[]> pdfs) {
        if (pdfs.size() == 1) {
            return pdfs.get(0);
        }
        PDFMergerUtility merger = new PDFMergerUtility();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        merger.setDestinationStream(out);
        pdfs.forEach(p -> merger.addSource(new RandomAccessReadBuffer(p)));
        try {
            merger.mergeDocuments(IOUtils.createMemoryOnlyStreamCache());
        } catch (IOException e) {
            throw NpErrors.bad("Этикетки разных кабинетов не объединились в один файл — распечатайте заказы по одному");
        }
        return out.toByteArray();
    }
}
