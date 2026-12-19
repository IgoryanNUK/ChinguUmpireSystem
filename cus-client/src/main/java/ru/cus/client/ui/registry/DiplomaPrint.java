package ru.cus.client.ui.registry;

import java.awt.*;
import java.awt.font.*;
import java.awt.image.BufferedImage;
import java.awt.print.*;
import java.util.List;
import javax.print.PrintService;
import javax.print.attribute.standard.MediaSizeName;

/** Coordinates are physical millimetres from the upper left of the sheet. */
final class DiplomaPrint {
    static final double MM=72.0/25.4;
    record Line(String text,double x,double y,double size,boolean bold,int align,double width){}
    record Page(String font,List<Line> lines) {
        void draw(Graphics2D g,PageFormat bounds){
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS,RenderingHints.VALUE_FRACTIONALMETRICS_ON);
            g.setColor(Color.BLACK);
            var frc=new FontRenderContext(null,true,true);
            var boxes=new java.util.ArrayList<java.awt.geom.Rectangle2D>();
            for(var line:lines){
                if(line.text().isBlank())continue;
                var font=new Font(font(),line.bold()?Font.BOLD:Font.PLAIN,1).deriveFont((float)line.size());
                if(font.canDisplayUpTo(line.text())!=-1)throw new IllegalArgumentException("Шрифт не поддерживает часть символов.");
                var text=new TextLayout(line.text(),font,frc);
                if(text.getAdvance()>line.width()*MM){
                    float size=(float)(font.getSize2D()*line.width()*MM/text.getAdvance());
                    if(size<8)throw new IllegalArgumentException("Слишком длинная строка. Разбейте текст на строки.");
                    text=new TextLayout(line.text(),font.deriveFont(size),frc);
                }
                float x=(float)(line.x()*MM-text.getAdvance()*(line.align()+1)/2);
                float y=(float)(line.y()*MM);
                var rect=text.getBounds();
                rect.setRect(x+rect.getX(),y+rect.getY(),rect.getWidth(),rect.getHeight());
                if(bounds!=null){
                    if(!new java.awt.geom.Rectangle2D.Double(bounds.getImageableX(),bounds.getImageableY(),
                            bounds.getImageableWidth(),bounds.getImageableHeight()).contains(rect))
                        throw new IllegalArgumentException("Текст за пределами печати. Проверьте отступы.");
                    for(var other:boxes)if(rect.intersects(other))throw new IllegalArgumentException("Строки перекрываются. Измените отступы или кегль.");
                    boxes.add(rect);
                }
                text.draw(g,x,y);
            }
        }
        BufferedImage preview(){
            var image=new BufferedImage(840,1188,BufferedImage.TYPE_INT_RGB);
            var g=image.createGraphics();
            try{
                g.setColor(Color.WHITE);g.fillRect(0,0,840,1188);
                g.scale(4/MM,4/MM);draw(g,null);
            }finally{g.dispose();}
            return image;
        }
    }
    static String send(PrintService printer,List<Page> pages){
        try{
            var job=PrinterJob.getPrinterJob();
            job.setPrintService(printer);
            job.setCopies(1);job.setJobName("Chingu Umpire System — Грамоты");
            var format=job.defaultPage();
            format.setOrientation(PageFormat.PORTRAIT);
            var paper=new Paper();paper.setSize(210*MM,297*MM);
            paper.setImageableArea(0,0,210*MM,297*MM);
            format.setPaper(paper);format=job.validatePage(format);
            if(Math.abs(format.getWidth()/MM-210)>1||Math.abs(format.getHeight()/MM-297)>1)
                return "Проверьте поддержку А4 на выбранном принтере.";
            var check=new BufferedImage(1,1,BufferedImage.TYPE_INT_RGB).createGraphics();
            try{for(var p:pages)p.draw(check,format);}finally{check.dispose();}
            var book=new Book();
            book.append((graphics,pf,index)->{
                if(index>=pages.size())return Printable.NO_SUCH_PAGE;
                pages.get(index).draw((Graphics2D)graphics,pf);
                return Printable.PAGE_EXISTS;
            },format,pages.size());
            job.setPageable(book);
            var attributes=new javax.print.attribute.HashPrintRequestAttributeSet();
            attributes.add(MediaSizeName.ISO_A4);
            attributes.add(javax.print.attribute.standard.Sides.ONE_SIDED);
            attributes.add(new javax.print.attribute.standard.Copies(1));
            job.print(attributes);
            return "";
        }catch(Exception e){return "Не удалось отправить задание. "+java.util.Objects.toString(e.getMessage(),"Проверьте принтер.");}
    }
}
